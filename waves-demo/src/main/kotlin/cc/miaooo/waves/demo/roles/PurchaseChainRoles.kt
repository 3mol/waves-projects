package cc.miaooo.waves.demo.roles

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfig
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

private val DEMO_SKUS = listOf("DEMO-SKU-01", "DEMO-SKU-02", "DEMO-SKU-03")

private fun RoleConfig.extraInt(key: String, defaultValue: Int): Int =
    (extra[key] as? Number)?.toInt() ?: extra[key]?.toString()?.toIntOrNull() ?: defaultValue

private fun RoleConfig.extraDouble(key: String, defaultValue: Double): Double =
    (extra[key] as? Number)?.toDouble() ?: extra[key]?.toString()?.toDoubleOrNull() ?: defaultValue

/**
 * 采购员：监控主仓库存低于阈值且无在途采购单时自动建采购单并提交；同时提交存量 DRAFT 单。
 */
@Component
class BuyerRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "buyer"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val draftPos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/purchase-order?page=0&size=${config.batchSize}&status=DRAFT",
        )
        val draftTasks = draftPos.path("content").mapNotNull { node ->
            val code = node.path("purchaseOrderCode").asText("")
            if (code.isBlank()) null
            else PendingTask(
                docType = "PURCHASE_ORDER",
                docCode = code,
                action = "purchase_order.submit",
                fromStatus = "DRAFT",
                toStatus = "SUBMITTED",
                payload = node,
            )
        }

        val threshold = config.extraInt("reorderThreshold", 200)
        val reorderQty = config.extraInt("reorderQty", 300)
        val invList = http.getJson(role, config.actor, runId, "/api/inventory/by-warehouse/${props.warehouseCode}")
        val availableBySku = invList.associate {
            it.path("skuCode").asText() to it.path("availableQty").asInt(0)
        }
        val activePos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/purchase-order?page=0&size=50&status=SUBMITTED&status=CONFIRMED&status=SHIPPED&status=PARTIAL_RECEIVED",
        )
        val inTransitSkus = buildSet {
            activePos.path("content").forEach { po ->
                po.path("items").forEach { item ->
                    val sku = item.path("skuCode").asText("")
                    if (sku.isNotBlank()) add(sku)
                }
            }
            draftPos.path("content").forEach { po ->
                po.path("items").forEach { item ->
                    val sku = item.path("skuCode").asText("")
                    if (sku.isNotBlank()) add(sku)
                }
            }
        }

        val reorderTasks = DEMO_SKUS.mapNotNull { sku ->
            val available = availableBySku[sku] ?: 0
            if (available < threshold && sku !in inTransitSkus) {
                PendingTask(
                    docType = "REORDER_SKU",
                    docCode = sku,
                    action = "purchase_order.create_and_submit",
                    fromStatus = "LOW_STOCK",
                    toStatus = "SUBMITTED",
                    refCodes = mapOf("skuCode" to sku, "reorderQty" to reorderQty.toString()),
                    payload = invList,
                )
            } else {
                null
            }
        }

        val total = draftPos.path("total").asLong(draftTasks.size.toLong()) + reorderTasks.size
        return PollResult(backlog = total, tasks = (draftTasks + reorderTasks).take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "purchase_order.submit" ->
                http.putJson(role, config.actor, runId, "/api/purchase-order/code/${task.docCode}/submit")
                    .path("status").asText()
            "purchase_order.create_and_submit" -> {
                val poCode = "DEMO-PO-${UUID.randomUUID().toString().take(8).uppercase()}"
                val qty = task.refCodes["reorderQty"]?.toIntOrNull() ?: config.extraInt("reorderQty", 300)
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/purchase-order",
                    mapOf(
                        "purchaseOrderCode" to poCode,
                        "supplierCode" to props.supplierCode,
                        "items" to listOf(
                            mapOf("skuCode" to task.docCode, "quantity" to qty, "unitPrice" to BigDecimal("25.00")),
                        ),
                    ),
                )
                http.putJson(role, config.actor, runId, "/api/purchase-order/code/$poCode/submit")
                    .path("status").asText()
            }
            else -> null
        }
    }
}

/**
 * 供应商：PurchaseOrder SUBMITTED -> CONFIRMED -> SHIPPED。
 */
@Component
class SupplierRole : RoleHandler {
    override val role: String = "supplier"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val submitted = http.getJson(
            role,
            config.actor,
            runId,
            "/api/purchase-order?page=0&size=${config.batchSize}&status=SUBMITTED",
        )
        val confirmed = http.getJson(
            role,
            config.actor,
            runId,
            "/api/purchase-order?page=0&size=${config.batchSize}&status=CONFIRMED",
        )
        val tasks = mutableListOf<PendingTask>()
        confirmed.path("content").forEach { node ->
            val code = node.path("purchaseOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "PURCHASE_ORDER",
                        docCode = code,
                        action = "purchase_order.ship",
                        fromStatus = "CONFIRMED",
                        toStatus = "SHIPPED",
                        payload = node,
                    ),
                )
            }
        }
        submitted.path("content").forEach { node ->
            val code = node.path("purchaseOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "PURCHASE_ORDER",
                        docCode = code,
                        action = "purchase_order.confirm",
                        fromStatus = "SUBMITTED",
                        toStatus = "CONFIRMED",
                        payload = node,
                    ),
                )
            }
        }
        val total = submitted.path("total").asLong(0L) + confirmed.path("total").asLong(0L)
        return PollResult(backlog = total, tasks = tasks.take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        val op = if (task.action == "purchase_order.ship") "ship" else "confirm"
        return http.putJson(role, config.actor, runId, "/api/purchase-order/code/${task.docCode}/$op")
            .path("status").asText()
    }
}

/**
 * 收货员：SHIPPED/PARTIAL_RECEIVED 采购单创建收货单（支持部分收货）并确认；兜底确认 PROCESSING 入库单。
 */
@Component
class ReceiverRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "receiver"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val draftReceives = http.getJson(
            role,
            config.actor,
            runId,
            "/api/receive-order?page=0&size=${config.batchSize}&status=DRAFT",
        )
        val shippablePos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/purchase-order?page=0&size=${config.batchSize}&status=SHIPPED&status=PARTIAL_RECEIVED",
        )
        val processingInbounds = http.getJson(
            role,
            config.actor,
            runId,
            "/api/inbound-order?page=0&size=${config.batchSize}&status=PROCESSING",
        )

        val tasks = mutableListOf<PendingTask>()
        draftReceives.path("content").forEach { node ->
            val code = node.path("receiveOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "RECEIVE_ORDER",
                        docCode = code,
                        action = "receive_order.confirm",
                        fromStatus = "DRAFT",
                        toStatus = "CONFIRMED",
                        payload = node,
                    ),
                )
            }
        }
        processingInbounds.path("content").forEach { node ->
            val code = node.path("inboundOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "INBOUND_ORDER",
                        docCode = code,
                        action = "inbound_order.confirm",
                        fromStatus = "PROCESSING",
                        toStatus = "CONFIRMED",
                        payload = node,
                    ),
                )
            }
        }
        shippablePos.path("content").forEach { node ->
            val code = node.path("purchaseOrderCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "PURCHASE_ORDER_TO_RECEIVE",
                        docCode = code,
                        action = "receive_order.create_and_confirm",
                        fromStatus = node.path("status").asText("SHIPPED"),
                        toStatus = "CONFIRMED",
                        refCodes = mapOf("purchaseOrder" to code),
                        payload = node,
                    ),
                )
            }
        }
        val total = draftReceives.path("total").asLong(0L) +
            shippablePos.path("total").asLong(0L) +
            processingInbounds.path("total").asLong(0L)
        return PollResult(backlog = total, tasks = tasks.take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "receive_order.confirm" ->
                http.putJson(role, config.actor, runId, "/api/receive-order/code/${task.docCode}/confirm")
                    .path("status").asText()
            "inbound_order.confirm" ->
                http.putJson(role, config.actor, runId, "/api/inbound-order/code/${task.docCode}/confirm")
                    .path("status").asText()
            "receive_order.create_and_confirm" -> {
                val partialRate = config.extraDouble("partialReceiveRate", 0.0)
                val isPartial = partialRate > 0.0 && ThreadLocalRandom.current().nextDouble() < partialRate
                val supplierCode = task.payload.path("supplierCode").asText(props.supplierCode)
                val items = task.payload.path("items").mapNotNull { item ->
                    val sku = item.path("skuCode").asText("")
                    val remaining = item.path("quantity").asInt(0) - item.path("receivedQuantity").asInt(0)
                    if (sku.isBlank() || remaining <= 0) {
                        null
                    } else {
                        val qty = if (isPartial && remaining > 1) (remaining / 2).coerceAtLeast(1) else remaining
                        mapOf("purchaseOrderCode" to task.docCode, "skuCode" to sku, "quantity" to qty)
                    }
                }
                if (items.isEmpty()) return null
                val roCode = "DEMO-RO-${UUID.randomUUID().toString().take(8).uppercase()}"
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/receive-order",
                    mapOf(
                        "receiveOrderCode" to roCode,
                        "supplierCode" to supplierCode,
                        "warehouseCode" to props.warehouseCode,
                        "items" to items,
                    ),
                )
                http.putJson(role, config.actor, runId, "/api/receive-order/code/$roCode/confirm")
                    .path("status").asText()
            }
            else -> null
        }
    }
}
