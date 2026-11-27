package cc.miaooo.waves.common.security

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.boot.SpringApplication
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.support.GenericApplicationContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PermissionReporterTest {

    enum class DemoPerm(
        override val code: String,
        override val displayName: String,
        override val domain: String = "demo",
        override val group: String = "示例",
    ) : BasePermission {
        ITEM_READ("demo:item:read", "查看示例"),
        ITEM_WRITE("demo:item:write", "编辑示例"),
        MENU_ONLY("demo:menu:read", "纯菜单示例"),
    }

    @Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
    @Retention(AnnotationRetention.RUNTIME)
    @PermissionBinding
    annotation class DemoRequire(vararg val value: DemoPerm)

    @RestController
    class DemoController {
        // 故意只引用 ITEM_READ，验证 ITEM_WRITE 和 MENU_ONLY 也会全量提取
        @DemoRequire(DemoPerm.ITEM_READ)
        @GetMapping("/api/demo/items")
        fun list(): String = "ok"
    }

    private var server: HttpServer? = null
    private var reporter: PermissionReporter? = null

    @AfterEach
    fun tearDown() {
        reporter?.destroy()
        server?.stop(0)
    }

    @Test
    fun `collects all enum constants from controller annotation and providers`() {
        val ctx = GenericApplicationContext()
        ctx.registerBean("demoController", DemoController::class.java, java.util.function.Supplier { DemoController() })
        ctx.refresh()
        val mapping = RequestMappingHandlerMapping()
        mapping.applicationContext = ctx
        mapping.afterPropertiesSet()

        val extra = object : BasePermission {
            override val code = "demo:extra:export"
            override val displayName = "导出示例"
            override val domain = "demo"
            override val group = "扩展"
        }
        val provider = BasePermissionProvider { listOf(extra) }

        val rep = PermissionReporter(
            properties = WavesAuthProperties().apply {
                permissionReport.enabled = false
                permissionReport.scanPackages = listOf("cc.miaooo.waves.common.security.scanfixture")
            },
            serviceName = "waves-demo",
            handlerMappings = listOf(mapping),
            providers = listOf(provider),
        )
        reporter = rep

        val perms = rep.collectPermissions()
        assertThat(perms.map { it.code }).containsExactlyInAnyOrder(
            "demo:item:read",
            "demo:item:write",
            "demo:menu:read",
            "demo:extra:export",
            "fixture:menu:read",
            "fixture:menu:write",
        )
        ctx.close()
    }

    @Test
    fun `fails fast when duplicate code has conflicting metadata`() {
        val p1 = BasePermissionProvider {
            listOf(
                object : BasePermission {
                    override val code = "dup:code:read"
                    override val displayName = "名称A"
                    override val domain = "dup"
                    override val group = "分组"
                },
                object : BasePermission {
                    override val code = "dup:code:read"
                    override val displayName = "名称B"
                    override val domain = "dup"
                    override val group = "分组"
                },
            )
        }
        val rep = PermissionReporter(
            properties = WavesAuthProperties(),
            serviceName = "waves-demo",
            providers = listOf(p1),
        )
        reporter = rep

        assertThatThrownBy { rep.collectPermissions() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("dup:code:read")
    }

    @Test
    fun `retries async with exponential backoff until waves-auth returns 200 and sends internal token`() {
        val attempts = AtomicInteger(0)
        val receivedBodies = CopyOnWriteArrayList<String>()
        val receivedTokens = CopyOnWriteArrayList<String?>()

        val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        httpServer.createContext("/api/iam/internal/permissions/sync") { ex ->
            val token = ex.requestHeaders.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN)
            val body = ex.requestBody.readAllBytes().toString(Charsets.UTF_8)
            receivedTokens.add(token)
            receivedBodies.add(body)

            val n = attempts.incrementAndGet()
            val (status, resp) = if (n == 1) {
                503 to """{"code":503,"message":"unavailable"}"""
            } else {
                200 to """{"code":200,"message":"success","data":{"serviceName":"waves-demo"}}"""
            }
            val bytes = resp.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
            ex.close()
        }
        httpServer.start()
        server = httpServer

        val secret = "test-secret-for-permission-reporter-32bytes"
        val props = WavesAuthProperties().apply {
            authServiceUrl = "http://127.0.0.1:${httpServer.address.port}"
            internalSecret = secret
            permissionReport.enabled = true
            permissionReport.initialDelayMs = 10L
            permissionReport.retryInitialDelayMs = 200L
            permissionReport.retryMaxDelayMs = 500L
            permissionReport.maxAttempts = 5
        }

        val provider = BasePermissionProvider { listOf(DemoPerm.ITEM_READ) }
        val rep = PermissionReporter(
            properties = props,
            serviceName = "waves-demo",
            providers = listOf(provider),
        )
        reporter = rep

        val ctx = GenericApplicationContext().apply { refresh() }
        rep.onApplicationEvent(
            ApplicationReadyEvent(SpringApplication(Any::class.java), emptyArray(), ctx, Duration.ofMillis(1)),
        )

        await().atMost(5, TimeUnit.SECONDS).untilAsserted {
            assertThat(attempts.get()).isEqualTo(2)
        }

        val verified = WavesAuthTokenCodec.verify(receivedTokens.last()!!, secret)
        assertThat(verified).isNotNull
        assertThat(verified!!.type).isEqualTo(PrincipalType.INTERNAL_SERVICE)
        assertThat(verified.serviceName).isEqualTo("waves-demo")
        assertThat(receivedBodies.last()).contains("\"serviceName\":\"waves-demo\"").contains("demo:item:read")
        ctx.close()
    }
}
