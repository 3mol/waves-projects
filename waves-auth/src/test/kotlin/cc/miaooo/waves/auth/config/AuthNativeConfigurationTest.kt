package cc.miaooo.waves.auth.config

import cc.miaooo.waves.auth.enum.UserStatus
import cc.miaooo.waves.auth.security.IamPermission
import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import cc.miaooo.waves.auth.session.AuthSessionProperties
import cc.miaooo.waves.auth.session.SessionRecord
import cc.miaooo.waves.auth.session.UserAuthzSnapshot
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.RuntimeHints
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates

class AuthNativeConfigurationTest {

    @Test
    fun `provides all auth permissions and registers reflection hints`() {
        val config = AuthNativeConfiguration()
        assertThat(config.authPermissionProvider().permissions())
            .containsExactlyElementsOf(IamPermission.entries)

        val hints = RuntimeHints()
        AuthRuntimeHints().registerHints(hints, javaClass.classLoader)

        listOf(
            IamPermission::class.java,
            SessionRecord::class.java,
            UserAuthzSnapshot::class.java,
            UserStatus::class.java,
        ).forEach { cls ->
            assertThat(RuntimeHintsPredicates.reflection().onType(cls)).accepts(hints)
        }

        listOf(
            AuthSessionProperties::class.java,
            AuthBootstrapProperties::class.java,
        ).forEach { cls ->
            assertThat(
                RuntimeHintsPredicates.reflection().onType(cls)
                    .withMemberCategories(
                        MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
                        MemberCategory.INVOKE_DECLARED_METHODS,
                        MemberCategory.DECLARED_FIELDS,
                    ),
            ).accepts(hints)
        }
    }
}
