package cc.miaooo.waves.demo

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfigPatchRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class P5ChaosTests {

    @Test
    fun `chaos scenario enables duplicateSubmitRate and manager validates range`() {
        val manager = DemoConfigManager(DemoProperties())
        val chaos = manager.applyScenario("chaos")
        assertThat(chaos.roles.first { it.role == "order_reviewer" }.duplicateSubmitRate).isEqualTo(0.15)
        assertThat(chaos.roles.first { it.role == "packer" }.duplicateSubmitRate).isEqualTo(0.15)

        val updated = manager.patchRole(
            "picker",
            RoleConfigPatchRequest(version = chaos.version, duplicateSubmitRate = 0.25),
        )
        assertThat(updated.roles.first { it.role == "picker" }.duplicateSubmitRate).isEqualTo(0.25)

        assertThatThrownBy {
            manager.patchRole(
                "picker",
                RoleConfigPatchRequest(version = updated.version, duplicateSubmitRate = 1.5),
            )
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)
    }
}
