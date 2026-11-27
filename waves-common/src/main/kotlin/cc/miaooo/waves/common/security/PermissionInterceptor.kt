package cc.miaooo.waves.common.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.util.AntPathMatcher
import org.springframework.util.ClassUtils
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerInterceptor
import java.lang.reflect.AnnotatedElement
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * 基于 `@PermissionBinding` / `@RequireRole` / `@AuthenticatedOnly` / `@PublicEndpoint` 的零反射运行时鉴权拦截器。
 *
 * 每个 Controller 方法首次命中时解析注解元数据并缓存在 [ConcurrentHashMap] 中，后续请求直接查表校验。
 */
class PermissionInterceptor(
    private val properties: WavesAuthProperties,
) : HandlerInterceptor {

    private val pathMatcher = AntPathMatcher()
    private val cache = ConcurrentHashMap<HandlerKey, PermissionRequirement>()

    private data class HandlerKey(val controllerClass: Class<*>, val method: Method)

    sealed interface PermissionRequirement {
        data object Public : PermissionRequirement
        data object Authenticated : PermissionRequirement
        data object Unannotated : PermissionRequirement
        data class Required(
            val permissions: List<String>,
            val permissionLogical: LogicalMode,
            val roles: List<String>,
            val roleLogical: LogicalMode,
        ) : PermissionRequirement
    }

    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        if (!properties.enforce || handler !is HandlerMethod) {
            return true
        }
        val path = AuthContextFilter.resolveRequestPath(request)
        if (!path.startsWith("/api/") || properties.publicPaths.any { pathMatcher.match(it, path) }) {
            return true
        }

        val requirement = resolveRequirement(handler)
        if (requirement is PermissionRequirement.Public) {
            return true
        }

        val principal = AuthContextHolder.get()
            ?: throw WavesUnauthorizedException("未登录或会话已失效")

        if (principal.isInternalService()) {
            return true
        }

        return when (requirement) {
            PermissionRequirement.Public -> true
            PermissionRequirement.Authenticated -> true
            PermissionRequirement.Unannotated -> {
                if (properties.requireAnnotationByDefault) {
                    throw WavesAccessDeniedException("接口未声明访问权限，默认拒绝访问")
                }
                true
            }
            is PermissionRequirement.Required -> {
                if (principal.isAdmin()) {
                    return true
                }
                if (requirement.permissions.isNotEmpty()) {
                    val permMatched = when (requirement.permissionLogical) {
                        LogicalMode.ANY -> requirement.permissions.any { principal.hasPermission(it) }
                        LogicalMode.AND -> requirement.permissions.all { principal.hasPermission(it) }
                    }
                    if (!permMatched) {
                        throw WavesAccessDeniedException("无权执行此操作: 需要权限 ${requirement.permissions}")
                    }
                }
                if (requirement.roles.isNotEmpty()) {
                    val roleMatched = when (requirement.roleLogical) {
                        LogicalMode.ANY -> requirement.roles.any { it in principal.roles }
                        LogicalMode.AND -> requirement.roles.all { it in principal.roles }
                    }
                    if (!roleMatched) {
                        throw WavesAccessDeniedException("无权执行此操作: 需要角色 ${requirement.roles}")
                    }
                }
                true
            }
        }
    }

    internal fun resolveRequirement(handler: HandlerMethod): PermissionRequirement {
        val targetClass = ClassUtils.getUserClass(handler.beanType)
        val key = HandlerKey(targetClass, handler.method)
        return cache.computeIfAbsent(key) {
            parseFromElement(handler.method)
                ?: parseFromElement(targetClass)
                ?: PermissionRequirement.Unannotated
        }
    }

    private fun parseFromElement(element: AnnotatedElement): PermissionRequirement? {
        if (element.isAnnotationPresent(PublicEndpoint::class.java)) {
            return PermissionRequirement.Public
        }

        val boundPermissions = mutableListOf<String>()
        var permLogical = LogicalMode.ANY
        for (annotation in element.annotations) {
            val annType = annotation.annotationClass.java
            if (annType.isAnnotationPresent(PermissionBinding::class.java)) {
                val codes = extractPermissionCodes(annotation, annType)
                if (codes.isNotEmpty()) {
                    boundPermissions.addAll(codes)
                    permLogical = extractLogicalMode(annotation, annType)
                }
            }
        }

        val roleAnn = element.getAnnotation(RequireRole::class.java)
        val roles = roleAnn?.value?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val roleLogical = roleAnn?.logical ?: LogicalMode.ANY

        if (boundPermissions.isNotEmpty() || roles.isNotEmpty()) {
            return PermissionRequirement.Required(
                permissions = boundPermissions.distinct(),
                permissionLogical = permLogical,
                roles = roles.distinct(),
                roleLogical = roleLogical,
            )
        }

        if (element.isAnnotationPresent(AuthenticatedOnly::class.java)) {
            return PermissionRequirement.Authenticated
        }

        return null
    }

    private fun extractPermissionCodes(annotation: Annotation, annType: Class<out Annotation>): List<String> {
        val valueMethod = annType.methods.firstOrNull { it.name == "value" && it.parameterCount == 0 }
            ?: return emptyList()
        val raw = runCatching { valueMethod.invoke(annotation) }.getOrNull() ?: return emptyList()
        return when (raw) {
            is Array<*> -> raw.filterIsInstance<BasePermission>().map { it.code }
            is BasePermission -> listOf(raw.code)
            else -> emptyList()
        }
    }

    private fun extractLogicalMode(annotation: Annotation, annType: Class<out Annotation>): LogicalMode {
        val logicalMethod = annType.methods.firstOrNull { it.name == "logical" && it.parameterCount == 0 }
            ?: return LogicalMode.ANY
        return (runCatching { logicalMethod.invoke(annotation) }.getOrNull() as? LogicalMode)
            ?: LogicalMode.ANY
    }
}
