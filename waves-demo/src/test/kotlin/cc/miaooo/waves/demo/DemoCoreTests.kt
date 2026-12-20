package cc.miaooo.waves.demo

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.GlobalConfigPatchRequest
import cc.miaooo.waves.demo.config.RoleConfigPatchRequest
import cc.miaooo.waves.demo.config.ThinkTimeConfig
import cc.miaooo.waves.demo.config.ThinkTimeDistribution
import cc.miaooo.waves.demo.engine.InFlightClaimRegistry
import cc.miaooo.waves.demo.engine.ThinkTimeSampler
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionResult
import cc.miaooo.waves.demo.logging.ActionRingBuffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant

class DemoCoreTests {

    @Test
    fun `think time sampler handles fixed, uniform and lognormal distributions`() {
        val sampler = ThinkTimeSampler()

        val fixed = sampler.sampleMs(ThinkTimeConfig(ThinkTimeDistribution.FIXED, 1000, 1000), timeScale = 0.5)
        assertThat(fixed).isEqualTo(500L)

        val uniform = sampler.sampleMs(
            ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, 100, 300),
            timeScale = 1.0,
            nextUniform = { 0.5 },
        )
        assertThat(uniform).isEqualTo(200L)

        val lognormalMedian = sampler.sampleMs(
            ThinkTimeConfig(ThinkTimeDistribution.LOGNORMAL, 800, 2000),
            timeScale = 1.0,
            nextGaussian = { 0.0 },
        )
        assertThat(lognormalMedian).isEqualTo(800L)
    }

    @Test
    fun `in-flight claim registry enforces mutual exclusion and backoff`() {
        val registry = InFlightClaimRegistry()
        val t0 = Instant.parse("2026-12-19T10:00:00Z")

        assertThat(registry.tryClaim("FULFILLMENT", "FO-1", now = t0)).isTrue()
        assertThat(registry.tryClaim("FULFILLMENT", "FO-1", now = t0.plusSeconds(1))).isFalse()

        registry.recordFailure("FULFILLMENT", "FO-1", now = t0, baseDelayMs = 2000L)
        assertThat(registry.isBackedOff("FULFILLMENT", "FO-1", now = t0.plusMillis(1000))).isTrue()
        assertThat(registry.tryClaim("FULFILLMENT", "FO-1", now = t0.plusMillis(1000))).isFalse()
        assertThat(registry.tryClaim("FULFILLMENT", "FO-1", now = t0.plusMillis(2500))).isTrue()

        registry.recordSuccess("FULFILLMENT", "FO-1")
        assertThat(registry.isBackedOff("FULFILLMENT", "FO-1", now = t0.plusMillis(3000))).isFalse()

        repeat(5) {
            registry.recordFailure("FULFILLMENT", "FO-POISON", now = t0)
        }
        assertThat(registry.tryClaim("FULFILLMENT", "FO-POISON", now = t0.plusSeconds(3600))).isFalse()
        registry.clear()
        assertThat(registry.tryClaim("FULFILLMENT", "FO-POISON", now = t0.plusSeconds(3600))).isTrue()
    }

    @Test
    fun `config manager enforces optimistic version lock and validation rules`() {
        val manager = DemoConfigManager(DemoProperties())
        val initial = manager.snapshot()
        assertThat(initial.version).isEqualTo(1L)
        assertThat(initial.roles.map { it.role }).containsExactly(
            "order_reviewer",
            "picker",
            "packer",
            "carrier",
            "buyer",
            "supplier",
            "receiver",
            "transfer_planner",
            "transfer_ops",
            "finance",
            "task_user",
        )

        val afterGlobal = manager.patchGlobal(GlobalConfigPatchRequest(version = 1L, timeScale = 0.25))
        assertThat(afterGlobal.version).isEqualTo(2L)
        assertThat(afterGlobal.global.timeScale).isEqualTo(0.25)

        assertThatThrownBy {
            manager.patchGlobal(GlobalConfigPatchRequest(version = 1L, timeScale = 1.0))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.CONCURRENT_CONFLICT)

        assertThatThrownBy {
            manager.patchRole(
                "picker",
                RoleConfigPatchRequest(
                    version = 2L,
                    thinkTime = ThinkTimeConfig(ThinkTimeDistribution.UNIFORM, p50Ms = 1000, p95Ms = 500),
                ),
            )
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)

        assertThatThrownBy {
            manager.patchRole("nonexistent", RoleConfigPatchRequest(version = 2L, capacity = 1))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_ROLE_NOT_FOUND)

        val bottleneck = manager.applyScenario("bottleneck-picker")
        assertThat(bottleneck.scenario).isEqualTo("bottleneck-picker")
        assertThat(bottleneck.roles.first { it.role == "picker" }.capacity).isEqualTo(1)
        assertThat(bottleneck.roles.first { it.role == "picker" }.thinkTime.p50Ms).isEqualTo(6000L)
    }

    @Test
    fun `action ring buffer retains latest entries and filters by role`() {
        val buffer = ActionRingBuffer(DemoProperties(ringBufferSize = 100))
        repeat(5) { idx ->
            buffer.append(
                ActionLogEntry(
                    runId = "r1",
                    scenario = "steady",
                    role = if (idx % 2 == 0) "picker" else "packer",
                    actor = "demo",
                    worker = "w1",
                    action = "test",
                    docType = "DOC",
                    docCode = "D-$idx",
                    result = ActionResult.SUCCESS,
                ),
            )
        }
        val pickerLogs = buffer.listByRole("picker", limit = 2)
        assertThat(pickerLogs).hasSize(2)
        assertThat(pickerLogs.map { it.docCode }).containsExactly("D-4", "D-2")
    }
}
