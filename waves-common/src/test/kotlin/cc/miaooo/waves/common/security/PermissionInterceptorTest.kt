package cc.miaooo.waves.common.security

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.method.HandlerMethod

class PermissionInterceptorTest {

    enum class TestPerm(
        override val code: String,
        override val displayName: String,
        override val domain: String = "test",
        override val group: String = "测试分组",
    ) : BasePermission {
        READ("test:item:read", "查看"),
        WRITE("test:item:write", "编辑"),
        APPROVE("test:item:approve", "审批"),
    }

    @Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
    @Retention(AnnotationRetention.RUNTIME)
    @PermissionBinding
    annotation class TestRequire(
        vararg val value: TestPerm,
        val logical: LogicalMode = LogicalMode.ANY,
    )

    @Suppress("unused")
    open class SampleController {
        @TestRequire(TestPerm.READ)
        fun readItem() {}

        @TestRequire(TestPerm.READ, TestPerm.WRITE, logical = LogicalMode.ANY)
        fun anyOfReadOrWrite() {}

        @TestRequire(TestPerm.WRITE, TestPerm.APPROVE, logical = LogicalMode.AND)
        fun allOfWriteAndApprove() {}

        @RequireRole("MANAGER", "AUDITOR")
        fun roleGuarded() {}

        @RequireRole("MANAGER", "AUDITOR", logical = LogicalMode.AND)
        fun roleAllGuarded() {}

        @AuthenticatedOnly
        fun authenticatedOnly() {}

        @PublicEndpoint
        fun publicEndpoint() {}

        fun unannotated() {}
    }

    @Suppress("unused")
    @TestRequire(TestPerm.READ)
    class ClassGuardedController {
        fun inheritedRead() {}

        @TestRequire(TestPerm.WRITE)
        fun overriddenWrite() {}

        @PublicEndpoint
        fun overriddenPublic() {}
    }

    private val controller = SampleController()
    private val classGuarded = ClassGuardedController()

    @AfterEach
    fun tearDown() {
        AuthContextHolder.clear()
    }

    private fun invokePreHandle(
        interceptor: PermissionInterceptor,
        bean: Any,
        methodName: String,
        uri: String = "/api/test",
    ): Boolean {
        val method = bean.javaClass.getMethod(methodName)
        val handler = HandlerMethod(bean, method)
        val request = MockHttpServletRequest("GET", uri)
        val response = MockHttpServletResponse()
        return interceptor.preHandle(request, response, handler)
    }

    @Test
    fun `allows everything when enforce is disabled`() {
        val props = WavesAuthProperties().apply { enforce = false }
        val interceptor = PermissionInterceptor(props)

        assertThat(invokePreHandle(interceptor, controller, "readItem")).isTrue()
        assertThat(invokePreHandle(interceptor, controller, "unannotated")).isTrue()
    }

    @Test
    fun `checks permission ANY and AND modes correctly`() {
        val props = WavesAuthProperties().apply { enforce = true }
        val interceptor = PermissionInterceptor(props)

        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-1", permissions = setOf("test:item:write")),
        )
        assertThat(invokePreHandle(interceptor, controller, "anyOfReadOrWrite")).isTrue()

        assertThatThrownBy { invokePreHandle(interceptor, controller, "readItem") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        assertThatThrownBy { invokePreHandle(interceptor, controller, "allOfWriteAndApprove") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        AuthContextHolder.set(
            AuthPrincipal(
                type = PrincipalType.USER,
                userCode = "U-1",
                permissions = setOf("test:item:write", "test:item:approve"),
            ),
        )
        assertThat(invokePreHandle(interceptor, controller, "allOfWriteAndApprove")).isTrue()
    }

    @Test
    fun `method level annotation overrides class level annotation`() {
        val props = WavesAuthProperties().apply { enforce = true }
        val interceptor = PermissionInterceptor(props)

        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-1", permissions = setOf("test:item:read")),
        )
        assertThat(invokePreHandle(interceptor, classGuarded, "inheritedRead")).isTrue()
        assertThatThrownBy { invokePreHandle(interceptor, classGuarded, "overriddenWrite") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        AuthContextHolder.clear()
        assertThat(invokePreHandle(interceptor, classGuarded, "overriddenPublic")).isTrue()
    }

    @Test
    fun `checks RequireRole ANY and AND modes`() {
        val props = WavesAuthProperties().apply { enforce = true }
        val interceptor = PermissionInterceptor(props)

        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-1", roles = setOf("MANAGER")),
        )
        assertThat(invokePreHandle(interceptor, controller, "roleGuarded")).isTrue()
        assertThatThrownBy { invokePreHandle(interceptor, controller, "roleAllGuarded") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-1", roles = setOf("MANAGER", "AUDITOR")),
        )
        assertThat(invokePreHandle(interceptor, controller, "roleAllGuarded")).isTrue()
    }

    @Test
    fun `allows public without auth, authenticated only when logged in, internal service and admin bypass`() {
        val props = WavesAuthProperties().apply {
            enforce = true
            requireAnnotationByDefault = true
        }
        val interceptor = PermissionInterceptor(props)

        assertThat(invokePreHandle(interceptor, controller, "publicEndpoint")).isTrue()
        assertThatThrownBy { invokePreHandle(interceptor, controller, "authenticatedOnly") }
            .isInstanceOf(WavesUnauthorizedException::class.java)

        AuthContextHolder.set(AuthPrincipal(type = PrincipalType.USER, userCode = "U-VIEWER"))
        assertThat(invokePreHandle(interceptor, controller, "authenticatedOnly")).isTrue()
        assertThatThrownBy { invokePreHandle(interceptor, controller, "unannotated") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        // Fail-closed: even ADMIN is blocked on unannotated business endpoint when requireAnnotationByDefault=true
        AuthContextHolder.set(
            AuthPrincipal(type = PrincipalType.USER, userCode = "U-ADMIN", roles = setOf("ADMIN"), permissions = setOf("*")),
        )
        assertThat(invokePreHandle(interceptor, controller, "allOfWriteAndApprove")).isTrue()
        assertThatThrownBy { invokePreHandle(interceptor, controller, "unannotated") }
            .isInstanceOf(WavesAccessDeniedException::class.java)

        // Internal service passes through
        AuthContextHolder.set(AuthPrincipal(type = PrincipalType.INTERNAL_SERVICE, serviceName = "waves-task"))
        assertThat(invokePreHandle(interceptor, controller, "unannotated")).isTrue()
        assertThat(invokePreHandle(interceptor, controller, "allOfWriteAndApprove")).isTrue()
    }

    @Test
    fun `allows unannotated endpoints when requireAnnotationByDefault is false and skips non-api or publicPaths`() {
        val props = WavesAuthProperties().apply {
            enforce = true
            requireAnnotationByDefault = false
        }
        val interceptor = PermissionInterceptor(props)

        assertThat(invokePreHandle(interceptor, controller, "unannotated", "/actuator/health")).isTrue()

        AuthContextHolder.set(AuthPrincipal(type = PrincipalType.USER, userCode = "U-1"))
        assertThat(invokePreHandle(interceptor, controller, "unannotated", "/api/test")).isTrue()
    }
}
