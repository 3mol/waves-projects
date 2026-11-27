package cc.miaooo.waves.common.security

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition
import org.springframework.boot.autoconfigure.AutoConfigurationPackages
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.ApplicationListener
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AssignableTypeFilter
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.util.ClassUtils
import org.springframework.web.client.RestClient
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.lang.reflect.AnnotatedElement
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * 权限自动收集与上报器：
 *
 * 在 `ApplicationReadyEvent` 阶段扫描：
 * 1. 所有 MVC `HandlerMethod`（方法与 Controller 类）上带 `@PermissionBinding` 的枚举定义，提取全部枚举常量；
 * 2. 本服务基础包（及 `waves.auth.permission-report.scan-packages`）下的全部 [BasePermission] 子枚举；
 * 3. 注册的 [BasePermissionProvider] Bean。
 *
 * 启动主线程先执行本地元数据冲突校验（同编码不同名称/域/分组直接阻断启动），
 * 通过后在守护后台线程以指数退避向 `waves-auth` 上报（`POST /api/iam/internal/permissions/sync`）。
 */
class PermissionReporter(
    private val properties: WavesAuthProperties,
    private val serviceName: String,
    private val beanFactory: BeanFactory? = null,
    private val handlerMappings: List<RequestMappingHandlerMapping> = emptyList(),
    private val providers: List<BasePermissionProvider> = emptyList(),
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
) : ApplicationListener<ApplicationReadyEvent>, DisposableBean {

    constructor(
        properties: WavesAuthProperties,
        serviceName: String,
        beanFactory: BeanFactory,
        handlerMappingsProvider: ObjectProvider<RequestMappingHandlerMapping>,
        providersProvider: ObjectProvider<BasePermissionProvider>,
        objectMapperProvider: ObjectProvider<ObjectMapper>,
    ) : this(
        properties = properties,
        serviceName = serviceName,
        beanFactory = beanFactory,
        handlerMappings = handlerMappingsProvider.orderedStream().toList(),
        providers = providersProvider.orderedStream().toList(),
        objectMapper = objectMapperProvider.getIfAvailable { jacksonObjectMapper() },
    )

    private val log = LoggerFactory.getLogger(javaClass)

    private val restClient: RestClient = RestClient.builder()
        .requestFactory(
            SimpleClientHttpRequestFactory().apply {
                setConnectTimeout(Duration.ofSeconds(3))
                setReadTimeout(Duration.ofSeconds(5))
            },
        )
        .build()

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "waves-permission-reporter-$serviceName").apply {
            isDaemon = true
        }
    }

    override fun onApplicationEvent(event: ApplicationReadyEvent) {
        if (!properties.permissionReport.enabled) {
            return
        }
        val permissions = collectPermissions()
        if (permissions.isEmpty()) {
            log.info("未发现可上报的权限定义，跳过权限同步 (service={})", serviceName)
            return
        }
        val delayMs = properties.permissionReport.initialDelayMs.coerceAtLeast(0L)
        scheduleAttempt(
            permissions = permissions,
            attempt = 1,
            delayMs = delayMs,
            nextBackoffMs = properties.permissionReport.retryInitialDelayMs.coerceAtLeast(200L),
        )
    }

    fun collectPermissions(): List<PermissionMetadata> {
        val collected = LinkedHashMap<String, PermissionMetadata>()

        // 1. 扫描所有 HandlerMethod（类/方法）关联的 @PermissionBinding 注解枚举全量常量
        for (mapping in handlerMappings) {
            for (handlerMethod in mapping.handlerMethods.values) {
                val targetClass = ClassUtils.getUserClass(handlerMethod.beanType)
                collectFromAnnotatedElement(handlerMethod.method, collected)
                collectFromAnnotatedElement(targetClass, collected)
            }
        }

        // 2. 扫描服务所在包的 BasePermission 实现枚举类
        scanBasePackages(collected)

        // 3. 收集显式扩展 Provider
        for (provider in providers) {
            for (perm in provider.permissions()) {
                recordPermission(perm.toMetadata(), collected)
            }
        }

        return collected.values.sortedBy { it.code }
    }

    internal fun sendSync(permissions: List<PermissionMetadata>) {
        val url = "${properties.authServiceUrl.trimEnd('/')}/api/iam/internal/permissions/sync"
        val token = WavesAuthTokenCodec.sign(
            AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = serviceName),
            properties.internalSecret,
            properties.contextTtlSeconds,
        )
        val payload = mapOf(
            "serviceName" to serviceName,
            "permissions" to permissions,
        )
        val rawBody = restClient.post()
            .uri(url)
            .contentType(MediaType.APPLICATION_JSON)
            .header(AuthHeaders.HEADER_INTERNAL_TOKEN, token)
            .body(objectMapper.writeValueAsString(payload))
            .retrieve()
            .body(String::class.java)
            ?: throw IllegalStateException("权限同步返回空响应")

        val node = objectMapper.readTree(rawBody)
        val code = node.path("code").asInt(-1)
        if (code != 200) {
            throw IllegalStateException("权限同步失败 code=$code message=${node.path("message").asText()}")
        }
    }

    private fun scheduleAttempt(
        permissions: List<PermissionMetadata>,
        attempt: Int,
        delayMs: Long,
        nextBackoffMs: Long,
    ) {
        if (scheduler.isShutdown) return
        scheduler.schedule(
            {
                try {
                    sendSync(permissions)
                    log.info(
                        "权限元数据已成功同步至 waves-auth: service={}, count={}, attempt={}",
                        serviceName,
                        permissions.size,
                        attempt,
                    )
                } catch (e: Exception) {
                    val maxAttempts = properties.permissionReport.maxAttempts.coerceAtLeast(1)
                    if (attempt >= maxAttempts) {
                        log.error(
                            "权限同步达到最大重试次数 ({}) 仍失败: service={}, err={}",
                            maxAttempts,
                            serviceName,
                            e.message,
                        )
                    } else {
                        val maxRetryDelay = properties.permissionReport.retryMaxDelayMs.coerceAtLeast(500L)
                        log.warn(
                            "权限同步失败（第 {}/{} 次），{}ms 后重试: service={}, reason={}",
                            attempt,
                            maxAttempts,
                            nextBackoffMs,
                            serviceName,
                            e.message,
                        )
                        val doubled = min(nextBackoffMs * 2, maxRetryDelay)
                        scheduleAttempt(permissions, attempt + 1, nextBackoffMs, doubled)
                    }
                }
            },
            delayMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun collectFromAnnotatedElement(
        element: AnnotatedElement,
        collected: MutableMap<String, PermissionMetadata>,
    ) {
        for (annotation in element.annotations) {
            val annType = annotation.annotationClass.java
            if (!annType.isAnnotationPresent(PermissionBinding::class.java)) continue
            val valueMethod = annType.methods.firstOrNull { it.name == "value" && it.parameterCount == 0 } ?: continue
            val returnType = valueMethod.returnType
            val elementType = if (returnType.isArray) returnType.componentType else returnType
            collectEnumClass(elementType, collected)
        }
    }

    private fun scanBasePackages(collected: MutableMap<String, PermissionMetadata>) {
        val packages = linkedSetOf<String>()
        packages.addAll(properties.permissionReport.scanPackages)
        if (beanFactory != null && AutoConfigurationPackages.has(beanFactory)) {
            packages.addAll(AutoConfigurationPackages.get(beanFactory))
        }
        if (packages.isEmpty()) return

        val scanner = object : ClassPathScanningCandidateComponentProvider(false) {
            override fun isCandidateComponent(beanDefinition: AnnotatedBeanDefinition): Boolean =
                beanDefinition.metadata.isIndependent &&
                    !beanDefinition.metadata.isInterface &&
                    !beanDefinition.metadata.isAnnotation
        }
        scanner.addIncludeFilter(AssignableTypeFilter(BasePermission::class.java))

        val classLoader = ClassUtils.getDefaultClassLoader()
        for (basePackage in packages) {
            if (basePackage.isBlank()) continue
            for (candidate in scanner.findCandidateComponents(basePackage)) {
                val className = candidate.beanClassName ?: continue
                val cls = runCatching { ClassUtils.forName(className, classLoader) }.getOrNull() ?: continue
                collectEnumClass(cls, collected)
            }
        }
    }

    private fun collectEnumClass(cls: Class<*>, collected: MutableMap<String, PermissionMetadata>) {
        if (!cls.isEnum || !BasePermission::class.java.isAssignableFrom(cls)) return
        val constants = cls.enumConstants ?: return
        for (constant in constants) {
            if (constant is BasePermission) {
                recordPermission(constant.toMetadata(), collected)
            }
        }
    }

    private fun recordPermission(
        meta: PermissionMetadata,
        collected: MutableMap<String, PermissionMetadata>,
    ) {
        check(meta.code.isNotBlank() && meta.displayName.isNotBlank() && meta.domain.isNotBlank() && meta.group.isNotBlank()) {
            "权限元数据字段不可为空: $meta (service=$serviceName)"
        }
        val existing = collected[meta.code]
        if (existing != null && existing != meta) {
            throw IllegalStateException(
                "服务内权限编码定义冲突 (service=$serviceName, code=${meta.code}): existing=$existing, incoming=$meta",
            )
        }
        collected[meta.code] = meta
    }

    override fun destroy() {
        scheduler.shutdownNow()
    }
}
