package cc.miaooo.waves.demo

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoConfigManager
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.controller.DemoControlController
import cc.miaooo.waves.demo.engine.RoleEngine
import cc.miaooo.waves.demo.logging.ActionLogEntry
import cc.miaooo.waves.demo.logging.ActionResult
import cc.miaooo.waves.demo.logging.ActionRingBuffer
import cc.miaooo.waves.demo.logging.DemoEventLogger
import cc.miaooo.waves.demo.logging.DemoMetrics
import cc.miaooo.waves.demo.tracker.DocumentTracker
import cc.miaooo.waves.demo.tracker.InvariantChecker
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.mockito.Mockito.`when`
import java.time.Instant

class P3ObservabilityTests {

    private val mapper = jacksonObjectMapper()

    @Test
    fun `document tracker records timeline, resolves ref codes and alerts stuck once per status`() {
        val props = DemoProperties(stageSlaSeconds = 60L)
        val registry = SimpleMeterRegistry()
        val metrics = DemoMetrics(registry)
        val logger = DemoEventLogger(ActionRingBuffer(props), metrics, mapper)
        val tracker = DocumentTracker(props, logger, metrics)

        val t0 = Instant.parse("2026-12-19T10:00:00Z")
        tracker.recordAction(
            ActionLogEntry(
                runId = "r1",
                scenario = "steady",
                role = "picker",
                actor = "demo_picker",
                worker = "picker-1",
                action = "fulfillment.pick",
                docType = "FULFILLMENT",
                docCode = "FO-1",
                refCodes = mapOf("salesOrder" to "SO-1"),
                fromStatus = "PENDING",
                toStatus = "PICKING",
                thinkMs = 500,
                apiMs = 40,
                result = ActionResult.SUCCESS,
                traceId = "trace-123",
            ),
            now = t0,
        )

        val byRef = tracker.getTimeline("SO-1")
        assertThat(byRef).isNotNull
        assertThat(byRef!!.docCode).isEqualTo("FO-1")
        assertThat(byRef.currentStatus).isEqualTo("PICKING")
        assertThat(byRef.stages).hasSize(1)

        // 30s 后未超 SLA
        assertThat(tracker.detectStuck(t0.plusSeconds(30))).isEmpty()

        // 90s 后触发 STUCK；连续检测两次只计 1 次告警
        val stuck1 = tracker.detectStuck(t0.plusSeconds(90))
        val stuck2 = tracker.detectStuck(t0.plusSeconds(120))
        assertThat(stuck1).hasSize(1)
        assertThat(stuck1[0].docCode).isEqualTo("FO-1")
        assertThat(stuck2).hasSize(1)
        assertThat(registry.counter("demo_stuck_total", "stage", "FULFILLMENT:PICKING").count()).isEqualTo(1.0)
    }

    @Test
    fun `invariant checker detects negative stock, broken audit chain and aggregates DLT and outbox`() {
        val props = DemoProperties()
        val registry = SimpleMeterRegistry()
        val metrics = DemoMetrics(registry)
        val logger = DemoEventLogger(ActionRingBuffer(props), metrics, mapper)
        val http = Mockito.mock(RoleHttpClient::class.java)
        val checker = InvariantChecker(props, http, logger, metrics)

        fun eqStr(s: String): String = ArgumentMatchers.eq(s) ?: s
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-MAIN")))
            .thenReturn(mapper.readTree("""[{"skuCode":"DEMO-SKU-01","availableQty":-5,"lockedQty":0,"inTransitQty":0}]"""))
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-SUB")))
            .thenReturn(mapper.readTree("""[{"skuCode":"DEMO-SKU-02","availableQty":10,"lockedQty":0,"inTransitQty":0}]"""))
        `when`(
            http.getJson(
                eqStr("checker"),
                eqStr("admin"),
                eqStr("r1"),
                eqStr("/api/inventory/cost/audits/verify-chain?warehouseCode=DEMO-WH-MAIN&skuCode=DEMO-SKU-01"),
            ),
        ).thenReturn(mapper.readTree("""{"valid":false}"""))
        `when`(
            http.getJson(
                eqStr("checker"),
                eqStr("admin"),
                eqStr("r1"),
                eqStr("/api/inventory/cost/audits/verify-chain?warehouseCode=DEMO-WH-SUB&skuCode=DEMO-SKU-02"),
            ),
        ).thenReturn(mapper.readTree("""{"valid":true}"""))
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), ArgumentMatchers.startsWith("/api/ops/") ?: ""))
            .thenReturn(mapper.readTree("""{"total":2}"""))

        checker.runOnce("r1")

        val violations = checker.listViolations()
        assertThat(violations).hasSize(2)
        assertThat(violations.map { it.rule }).containsExactlyInAnyOrder("inventory_cost_audit_chain", "inventory_non_negative")
        val auditViolation = violations.first { it.rule == "inventory_cost_audit_chain" }
        assertThat(auditViolation.details["warehouseCode"]).isEqualTo("DEMO-WH-MAIN")
        assertThat(auditViolation.details["skuCode"]).isEqualTo("DEMO-SKU-01")
        Mockito.verify(http, Mockito.never())
            .getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), eqStr("/api/inventory/cost/audits/verify-chain"))
        assertThat(checker.latestOpsHealth.dltOpenCount).isEqualTo(14L)
        assertThat(checker.latestOpsHealth.outboxDeadCount).isEqualTo(16L)
        Mockito.verify(http).getJson(
            eqStr("checker"),
            eqStr("admin"),
            eqStr("r1"),
            eqStr("/api/ops/waves-base/outbox?status=DEAD&page=0&size=1"),
        )
        Mockito.verify(http, Mockito.never()).getJson(
            eqStr("checker"),
            eqStr("admin"),
            eqStr("r1"),
            eqStr("/api/ops/waves-base/dlt?status=OPEN&page=0&size=1"),
        )
    }

    @Test
    fun `invariant checker skips verify-chain when both warehouses have no inventory`() {
        val props = DemoProperties()
        val registry = SimpleMeterRegistry()
        val metrics = DemoMetrics(registry)
        val logger = DemoEventLogger(ActionRingBuffer(props), metrics, mapper)
        val http = Mockito.mock(RoleHttpClient::class.java)
        val checker = InvariantChecker(props, http, logger, metrics)

        fun eqStr(s: String): String = ArgumentMatchers.eq(s) ?: s
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-MAIN")))
            .thenReturn(mapper.readTree("""[]"""))
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), eqStr("/api/inventory/by-warehouse/DEMO-WH-SUB")))
            .thenReturn(mapper.readTree("""[]"""))
        `when`(http.getJson(eqStr("checker"), eqStr("admin"), eqStr("r1"), ArgumentMatchers.startsWith("/api/ops/") ?: ""))
            .thenReturn(mapper.readTree("""{"total":0}"""))

        checker.runOnce("r1")

        assertThat(checker.listViolations()).isEmpty()
        Mockito.verify(http, Mockito.never()).getJson(
            eqStr("checker"),
            eqStr("admin"),
            eqStr("r1"),
            ArgumentMatchers.startsWith("/api/inventory/cost/audits/verify-chain") ?: "",
        )
    }

    @Test
    fun `control controller returns report, timeline and run summary`() {
        val props = DemoProperties()
        val registry = SimpleMeterRegistry()
        val metrics = DemoMetrics(registry)
        val ringBuffer = ActionRingBuffer(props)
        val logger = DemoEventLogger(ringBuffer, metrics, mapper)
        val tracker = DocumentTracker(props, logger, metrics)
        val http = Mockito.mock(RoleHttpClient::class.java)
        val checker = InvariantChecker(props, http, logger, metrics)
        val configManager = DemoConfigManager(props)
        val engine = Mockito.mock(RoleEngine::class.java)
        `when`(engine.runId).thenReturn("run-1")
        `when`(engine.uptimeSeconds()).thenReturn(60L)
        `when`(engine.roleStats()).thenReturn(emptyList())

        val failedEntry = ActionLogEntry(
            runId = "run-1",
            scenario = "steady",
            role = "picker",
            actor = "demo_picker",
            worker = "picker-1",
            action = "fulfillment.create",
            docType = "SALES_ORDER",
            docCode = "SO-9",
            result = ActionResult.BIZ_ERROR,
            errorCode = 5004,
            errorMsg = "库存不足",
        )
        ringBuffer.append(failedEntry)
        tracker.recordAction(failedEntry)

        val controller = DemoControlController(props, configManager, engine, ringBuffer, http, tracker, checker, mapper)

        val report = controller.report().data!!
        assertThat(report.runId).isEqualTo("run-1")
        assertThat(report.errorSummary).hasSize(1)
        assertThat(report.errorSummary[0].role).isEqualTo("picker")
        assertThat(report.errorSummary[0].errorCode).isEqualTo(5004)

        val timeline = controller.docTimeline("SO-9").data
        assertThat(timeline).isNotNull
        assertThat(timeline!!.stages[0].errorCode).isEqualTo(5004)

        val summary = controller.runSummary("run-1").data!!
        assertThat(summary.runId).isEqualTo("run-1")
        assertThat(summary.uptimeSeconds).isEqualTo(60L)
    }
}
