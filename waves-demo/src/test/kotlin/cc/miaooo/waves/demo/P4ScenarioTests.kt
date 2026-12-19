package cc.miaooo.waves.demo

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.GlobalConfigPatchRequest
import cc.miaooo.waves.demo.config.ImportScenarioYamlRequest
import cc.miaooo.waves.demo.config.SaveScenarioRequest
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class P4ScenarioTests {

    private val mapper = jacksonObjectMapper()

    @Test
    fun `includes stress and chaos built-in scenarios`() {
        val manager = DemoConfigManager(DemoProperties())
        val names = manager.listScenarios().map { it.name }
        assertThat(names).containsExactly("smoke", "steady", "stress", "bottleneck-picker", "chaos")

        val stress = manager.applyScenario("stress")
        assertThat(stress.global.timeScale).isEqualTo(0.3)
        assertThat(stress.roles.first { it.role == "picker" }.capacity).isEqualTo(4)

        val chaos = manager.applyScenario("chaos")
        val reviewer = chaos.roles.first { it.role == "order_reviewer" }
        assertThat(reviewer.cancelRate).isEqualTo(0.15)
        assertThat(reviewer.claimEnabled).isFalse()
    }

    @Test
    fun `saves, applies and deletes custom scenarios while protecting built-ins`() {
        val manager = DemoConfigManager(DemoProperties())
        val snap = manager.snapshot()
        manager.patchGlobal(GlobalConfigPatchRequest(version = snap.version, timeScale = 0.2))

        val saved = manager.saveCurrentAsScenario(SaveScenarioRequest("my-fast", "快速测试场景"))
        assertThat(saved.builtIn).isFalse()
        assertThat(saved.active).isTrue()

        manager.applyScenario("steady")
        assertThat(manager.globalConfig().timeScale).isEqualTo(1.0)

        manager.applyScenario("my-fast")
        assertThat(manager.globalConfig().timeScale).isEqualTo(0.2)

        assertThatThrownBy { manager.deleteCustomScenario("steady") }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)

        manager.deleteCustomScenario("my-fast")
        assertThat(manager.currentScenario()).isEqualTo("steady")
    }

    @Test
    fun `exports current config to YAML and imports it back as custom scenario`() {
        val manager = DemoConfigManager(DemoProperties())
        manager.applyScenario("chaos")
        val exported = manager.exportCurrentAsYaml(mapper)
        assertThat(exported.fileName).isEqualTo("waves-demo-chaos.yaml")
        assertThat(exported.yaml).contains("name: chaos")

        val renamedYaml = exported.yaml.replaceFirst("name: chaos", "name: imported-chaos")
        val imported = manager.importFromYaml(ImportScenarioYamlRequest(renamedYaml, applyImmediately = true), mapper)
        assertThat(imported.scenario).isEqualTo("imported-chaos")
        assertThat(imported.roles.first { it.role == "carrier" }.errorRate).isEqualTo(0.15)

        assertThatThrownBy {
            manager.importFromYaml(ImportScenarioYamlRequest("not: [valid yaml"), mapper)
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)
    }
}
