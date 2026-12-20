package cc.miaooo.waves.demo.roles

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.RoleConfig
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

/**
 * 财务角色：聚合未出账 SettlementItem 建结算单，推进 DRAFT -> CONFIRMED -> RECONCILED -> PAYMENT/RECEIPT -> PAID -> CLOSED。
 */
@Component
class FinanceRole : RoleHandler {
    override val role: String = "finance"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val tasks = mutableListOf<PendingTask>()

        val draft = http.getJson(
            role,
            config.actor,
            runId,
            "/api/settlement-order?page=0&size=${config.batchSize}&status=DRAFT",
        )
        val confirmed = http.getJson(
            role,
            config.actor,
            runId,
            "/api/settlement-order?page=0&size=${config.batchSize}&status=CONFIRMED",
        )
        val reconciled = http.getJson(
            role,
            config.actor,
            runId,
            "/api/settlement-order?page=0&size=${config.batchSize}&status=RECONCILED&status=PARTIALLY_PAID",
        )
        val paid = http.getJson(
            role,
            config.actor,
            runId,
            "/api/settlement-order?page=0&size=${config.batchSize}&status=PAID",
        )
        val unbilledItems = http.getJson(
            role,
            config.actor,
            runId,
            "/api/settlement-item?unbilled=true&page=0&size=20",
        )

        paid.path("content").forEach { node ->
            val code = node.path("settlementOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(PendingTask("SETTLEMENT_ORDER", code, "settlement.close", "PAID", "CLOSED", payload = node))
            }
        }
        reconciled.path("content").forEach { node ->
            val code = node.path("settlementOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        "SETTLEMENT_ORDER",
                        code,
                        "settlement.pay",
                        node.path("status").asText("RECONCILED"),
                        "PAID",
                        payload = node,
                    ),
                )
            }
        }
        confirmed.path("content").forEach { node ->
            val code = node.path("settlementOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask("SETTLEMENT_ORDER", code, "settlement.reconcile", "CONFIRMED", "RECONCILED", payload = node),
                )
            }
        }
        draft.path("content").forEach { node ->
            val code = node.path("settlementOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(PendingTask("SETTLEMENT_ORDER", code, "settlement.confirm", "DRAFT", "CONFIRMED", payload = node))
            }
        }

        val itemGroups = unbilledItems.path("content")
            .filter { it.path("itemCode").asText("").isNotBlank() }
            .groupBy {
                Triple(
                    it.path("direction").asText("PAYABLE"),
                    it.path("counterpartyType").asText("SUPPLIER"),
                    it.path("counterpartyCode").asText(""),
                )
            }
            .filterKeys { it.third.isNotBlank() }

        itemGroups.forEach { (key, nodes) ->
            val groupId = "${key.first}:${key.second}:${key.third}"
            tasks.add(
                PendingTask(
                    docType = "SETTLEMENT_ITEM_GROUP",
                    docCode = groupId,
                    action = "settlement.create",
                    fromStatus = "UNBILLED",
                    toStatus = "DRAFT",
                    refCodes = mapOf(
                        "direction" to key.first,
                        "counterpartyType" to key.second,
                        "counterpartyCode" to key.third,
                        "itemCodes" to nodes.joinToString(",") { it.path("itemCode").asText() },
                    ),
                    payload = unbilledItems,
                ),
            )
        }

        val total = draft.path("total").asLong(0L) +
            confirmed.path("total").asLong(0L) +
            reconciled.path("total").asLong(0L) +
            paid.path("total").asLong(0L) +
            itemGroups.size
        return PollResult(backlog = total, tasks = tasks.take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "settlement.confirm" ->
                http.putJson(role, config.actor, runId, "/api/settlement-order/code/${task.docCode}/confirm")
                    .path("status").asText()
            "settlement.reconcile" ->
                http.putJson(role, config.actor, runId, "/api/settlement-order/code/${task.docCode}/reconcile")
                    .path("status").asText()
            "settlement.close" ->
                http.putJson(role, config.actor, runId, "/api/settlement-order/code/${task.docCode}/close")
                    .path("status").asText()
            "settlement.pay" -> {
                val totalAmount = task.payload.path("totalAmount").decimalValue() ?: BigDecimal.ZERO
                val paidAmount = task.payload.path("paidAmount").decimalValue() ?: BigDecimal.ZERO
                val remaining = totalAmount.subtract(paidAmount)
                if (remaining <= BigDecimal.ZERO) return null
                val direction = if (task.payload.path("direction").asText("PAYABLE") == "RECEIVABLE") {
                    "RECEIPT"
                } else {
                    "PAYMENT"
                }
                val payCode = "DEMO-PAY-${UUID.randomUUID().toString().take(8).uppercase()}"
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/payment",
                    mapOf(
                        "paymentCode" to payCode,
                        "settlementOrderCode" to task.docCode,
                        "direction" to direction,
                        "amount" to remaining,
                        "paidAt" to LocalDateTime.now().toString(),
                        "channel" to "BANK_TRANSFER",
                        "remark" to "waves-demo 自动结算",
                    ),
                )
                http.getJson(role, config.actor, runId, "/api/settlement-order/code/${task.docCode}")
                    .path("status").asText()
            }
            "settlement.create" -> {
                val direction = task.refCodes["direction"] ?: return null
                val counterpartyType = task.refCodes["counterpartyType"] ?: return null
                val counterpartyCode = task.refCodes["counterpartyCode"] ?: return null
                val itemCodes = task.refCodes["itemCodes"]?.split(",")?.filter { it.isNotBlank() } ?: return null
                if (itemCodes.isEmpty()) return null
                val soCode = "DEMO-STL-${UUID.randomUUID().toString().take(8).uppercase()}"
                val today = LocalDate.now()
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/settlement-order",
                    mapOf(
                        "settlementOrderCode" to soCode,
                        "direction" to direction,
                        "counterpartyType" to counterpartyType,
                        "counterpartyCode" to counterpartyCode,
                        "counterpartyName" to counterpartyCode,
                        "periodStart" to today.withDayOfMonth(1).toString(),
                        "periodEnd" to today.toString(),
                        "currencyCode" to "CNY",
                        "itemCodes" to itemCodes,
                    ),
                ).path("status").asText()
            }
            else -> null
        }
    }
}

/**
 * 任务中心用户（默认关闭，可在控制台开启）：无在途任务时触发一次 SKU 导出。
 */
@Component
class TaskUserRole : RoleHandler {
    override val role: String = "task_user"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val listNode = http.getJson(role, config.actor, runId, "/api/task")
        val hasActive = listNode.any {
            val st = it.path("status").asText("")
            st == "PENDING" || st == "RUNNING"
        }
        if (hasActive) {
            return PollResult(backlog = 0L, tasks = emptyList())
        }
        return PollResult(
            backlog = 1L,
            tasks = listOf(
                PendingTask(
                    docType = "EXPORT_TASK",
                    docCode = "importer.goods.sku",
                    action = "task.export_sku",
                    fromStatus = "IDLE",
                    toStatus = "PENDING",
                    payload = listNode,
                ),
            ),
        )
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return http.postJson(
            role,
            config.actor,
            runId,
            "/api/task/export",
            mapOf("type" to "importer.goods.sku", "paramsJson" to "{}"),
        ).path("status").asText()
    }
}
