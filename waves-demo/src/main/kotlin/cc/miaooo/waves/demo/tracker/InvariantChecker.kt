package cc.miaooo.waves.demo.tracker

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.logging.DemoEventLogger
import cc.miaooo.waves.demo.logging.DemoMetrics
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.ArrayDeque

data class InvariantViolation(
    val timestamp: String,
    val rule: String,
    val message: String,
    val details: Map<String, Any?> = emptyMap(),
)

data class OpsHealthSnapshot(
    val checkedAt: String = Instant.now().toString(),
    val dltOpenCount: Long = 0L,
    val outboxDeadCount: Long = 0L,
    val byService: Map<String, Map<String, Long>> = emptyMap(),
)

/**
 * 守恒断言与 DLT/Outbox 监控采集器：
 * 1. inventory_non_negative：主/次仓可用、锁定、在途均不得为负；
 * 2. inventory_cost_audit_chain：成本审计哈希链校验；
 * 3. dlt_outbox_scan：聚合各事件服务的 DLT OPEN 与 Outbox DEAD 数量。
 */
@Component
class InvariantChecker(
    private val props: DemoProperties,
    private val http: RoleHttpClient,
    private val eventLogger: DemoEventLogger,
    private val metrics: DemoMetrics,
) {
    private val dltOpsServices = listOf(
        "waves-order",
        "waves-goods",
        "waves-inventory",
        "waves-settlement",
        "waves-transfer",
        "waves-order-sync",
        "waves-stats",
    )

    private val outboxOpsServices = listOf(
        "waves-base",
        "waves-goods",
        "waves-inventory",
        "waves-order",
        "waves-order-sync",
        "waves-purchase",
        "waves-logistics",
        "waves-transfer",
    )

    private val violations = ArrayDeque<InvariantViolation>(200)

    @Volatile
    private var opsHealth: OpsHealthSnapshot = OpsHealthSnapshot()

    val latestOpsHealth: OpsHealthSnapshot get() = opsHealth

    fun runOnce(runId: String) {
        val pairs = linkedSetOf<Pair<String, String>>()
        checkWarehouseNonNegative(runId, props.warehouseCode).forEach { sku ->
            pairs.add(props.warehouseCode to sku)
        }
        checkWarehouseNonNegative(runId, props.subWarehouseCode).forEach { sku ->
            pairs.add(props.subWarehouseCode to sku)
        }
        checkAuditChain(runId, pairs)
        scanDltAndOutbox(runId)
    }

    @Synchronized
    fun listViolations(limit: Int = 50): List<InvariantViolation> =
        violations.toList().asReversed().take(limit.coerceIn(1, 200))

    private fun checkWarehouseNonNegative(runId: String, warehouseCode: String): Set<String> {
        val list = runCatching {
            http.getJson("checker", props.adminUsername, runId, "/api/inventory/by-warehouse/$warehouseCode")
        }.getOrNull() ?: return emptySet()
        val skus = linkedSetOf<String>()
        list.forEach { row ->
            val sku = row.path("skuCode").asText("")
            if (sku.isNotBlank()) {
                skus.add(sku)
            }
            val available = row.path("availableQty").asInt(0)
            val locked = row.path("lockedQty").asInt(0)
            val inTransit = row.path("inTransitQty").asInt(0)
            if (available < 0 || locked < 0 || inTransit < 0) {
                recordViolation(
                    rule = "inventory_non_negative",
                    message = "库存出现负数: $warehouseCode / $sku",
                    details = mapOf(
                        "warehouseCode" to warehouseCode,
                        "skuCode" to sku,
                        "availableQty" to available,
                        "lockedQty" to locked,
                        "inTransitQty" to inTransit,
                    ),
                )
            }
        }
        return skus
    }

    private fun checkAuditChain(runId: String, warehouseSkuPairs: Collection<Pair<String, String>>) {
        warehouseSkuPairs.forEach { (warehouseCode, skuCode) ->
            val node = runCatching {
                http.getJson(
                    "checker",
                    props.adminUsername,
                    runId,
                    "/api/inventory/cost/audits/verify-chain?warehouseCode=$warehouseCode&skuCode=$skuCode",
                )
            }.getOrNull() ?: return@forEach
            val valid = node.path("valid").asBoolean(true)
            if (!valid) {
                recordViolation(
                    rule = "inventory_cost_audit_chain",
                    message = "存货成本审计链校验失败: $warehouseCode / $skuCode",
                    details = mapOf(
                        "warehouseCode" to warehouseCode,
                        "skuCode" to skuCode,
                        "result" to node.toString(),
                    ),
                )
            }
        }
    }

    private fun scanDltAndOutbox(runId: String) {
        var totalDlt = 0L
        var totalDead = 0L
        val byService = LinkedHashMap<String, Map<String, Long>>()

        val allServices = linkedSetOf<String>().apply {
            addAll(dltOpsServices)
            addAll(outboxOpsServices)
        }
        allServices.forEach { svc ->
            val dlt = if (svc in dltOpsServices) {
                runCatching {
                    http.getJson("checker", props.adminUsername, runId, "/api/ops/$svc/dlt?status=OPEN&page=0&size=1")
                        .path("total").asLong(0L)
                }.getOrDefault(0L)
            } else {
                0L
            }
            val dead = if (svc in outboxOpsServices) {
                runCatching {
                    http.getJson("checker", props.adminUsername, runId, "/api/ops/$svc/outbox?status=DEAD&page=0&size=1")
                        .path("total").asLong(0L)
                }.getOrDefault(0L)
            } else {
                0L
            }
            totalDlt += dlt
            totalDead += dead
            if (dlt > 0L || dead > 0L) {
                byService[svc] = mapOf("dltOpen" to dlt, "outboxDead" to dead)
            }
        }
        metrics.setOpsCounts(totalDlt, totalDead)
        opsHealth = OpsHealthSnapshot(
            checkedAt = Instant.now().toString(),
            dltOpenCount = totalDlt,
            outboxDeadCount = totalDead,
            byService = byService,
        )
    }

    @Synchronized
    private fun recordViolation(rule: String, message: String, details: Map<String, Any?>) {
        if (violations.size >= 200) {
            violations.removeFirst()
        }
        violations.addLast(
            InvariantViolation(
                timestamp = Instant.now().toString(),
                rule = rule,
                message = message,
                details = details,
            ),
        )
        metrics.recordInvariantViolation(rule)
        eventLogger.invariantViolation(rule, message, details)
    }
}
