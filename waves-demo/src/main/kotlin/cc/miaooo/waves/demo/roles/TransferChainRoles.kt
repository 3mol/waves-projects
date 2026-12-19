package cc.miaooo.waves.demo.roles

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfig
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.util.UUID

private val TRANSFER_SKUS = listOf("DEMO-SKU-01", "DEMO-SKU-02", "DEMO-SKU-03")

private fun RoleConfig.extraIntOrDefault(key: String, defaultValue: Int): Int =
    (extra[key] as? Number)?.toInt() ?: extra[key]?.toString()?.toIntOrNull() ?: defaultValue

/**
 * 调拨计划员：确认 DRAFT 调拨单；监控次仓低库存且主仓富裕时，走 计划→额度→提交→调拨单 闭环。
 */
@Component
class TransferPlannerRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "transfer_planner"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val draftTos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-order?page=0&size=${config.batchSize}&status=DRAFT",
        )
        val draftTasks = draftTos.path("content").mapNotNull { node ->
            val code = node.path("transferOrderCode").asText("")
            if (code.isBlank()) null
            else PendingTask(
                docType = "TRANSFER_ORDER",
                docCode = code,
                action = "transfer_order.confirm",
                fromStatus = "DRAFT",
                toStatus = "CONFIRMED",
                payload = node,
            )
        }

        val threshold = config.extraIntOrDefault("transferThreshold", 50)
        val transferQty = config.extraIntOrDefault("transferQty", 50)
        val mainInv = http.getJson(role, config.actor, runId, "/api/inventory/by-warehouse/${props.warehouseCode}")
            .associate { it.path("skuCode").asText() to it.path("availableQty").asInt(0) }
        val subInv = http.getJson(role, config.actor, runId, "/api/inventory/by-warehouse/${props.subWarehouseCode}")
            .associate { it.path("skuCode").asText() to it.path("availableQty").asInt(0) }

        val activeTos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-order?page=0&size=50&status=DRAFT&status=CONFIRMED&status=WAREHOUSE_PROCESSING&status=WAIT_TRANSPORT&status=DISPATCHING&status=IN_TRANSIT",
        )
        val inFlightSkus = buildSet {
            activeTos.path("content").forEach { to ->
                to.path("items").forEach { item ->
                    val sku = item.path("skuCode").asText("")
                    if (sku.isNotBlank()) add(sku)
                }
            }
        }

        val planTasks = TRANSFER_SKUS.mapNotNull { sku ->
            val subQty = subInv[sku] ?: 0
            val mainQty = mainInv[sku] ?: 0
            if (subQty < threshold && mainQty >= transferQty + 100 && sku !in inFlightSkus) {
                PendingTask(
                    docType = "TRANSFER_REPLENISH",
                    docCode = sku,
                    action = "transfer_plan.create_and_order",
                    fromStatus = "LOW_SUB_STOCK",
                    toStatus = "CONFIRMED",
                    refCodes = mapOf("skuCode" to sku, "transferQty" to transferQty.toString()),
                    payload = draftTos,
                )
            } else {
                null
            }
        }

        val total = draftTos.path("total").asLong(draftTasks.size.toLong()) + planTasks.size
        return PollResult(backlog = total, tasks = (draftTasks + planTasks).take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "transfer_order.confirm" ->
                http.putJson(role, config.actor, runId, "/api/transfer-order/code/${task.docCode}/confirm")
                    .path("status").asText()
            "transfer_plan.create_and_order" -> {
                val qty = task.refCodes["transferQty"]?.toIntOrNull() ?: config.extraIntOrDefault("transferQty", 50)
                val suffix = UUID.randomUUID().toString().take(8).uppercase()
                val planCode = "DEMO-TP-$suffix"
                val impCode = "DEMO-IMP-$suffix"
                val toCode = "DEMO-TO-$suffix"

                http.postJson(role, config.actor, runId, "/api/transfer-plan", mapOf("transferPlanCode" to planCode))
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-plan/code/$planCode/quota-batches",
                    mapOf(
                        "importTaskCode" to impCode,
                        "lines" to listOf(
                            mapOf("toWarehouseCode" to props.subWarehouseCode, "skuCode" to task.docCode, "quantity" to qty),
                        ),
                    ),
                )
                http.putJson(role, config.actor, runId, "/api/transfer-plan/code/$planCode/submit")
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-order",
                    mapOf(
                        "transferOrderCode" to toCode,
                        "transferPlanCode" to planCode,
                        "fromWarehouseCode" to props.warehouseCode,
                        "toWarehouseCode" to props.subWarehouseCode,
                        "items" to listOf(mapOf("skuCode" to task.docCode, "quantity" to qty)),
                    ),
                )
                http.putJson(role, config.actor, runId, "/api/transfer-order/code/$toCode/confirm")
                    .path("status").asText()
            }
            else -> null
        }
    }
}

/**
 * 调拨仓/干线：TransferOrder(CONFIRMED) -> TransferFulfillment 建单/下发/装箱/量测/完箱/交运 -> MultiPackageShipment 发运与分箱签收。
 */
@Component
class TransferOpsRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "transfer_ops"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val tasks = mutableListOf<PendingTask>()

        val confirmedTos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-order?page=0&size=${config.batchSize}&status=CONFIRMED",
        )
        val pendingTfs = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-fulfillment?page=0&size=${config.batchSize}&status=PENDING",
        )
        val processingTfs = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-fulfillment?page=0&size=${config.batchSize}&status=WAREHOUSE_PROCESSING",
        )
        val waitTransportTfs = http.getJson(
            role,
            config.actor,
            runId,
            "/api/transfer-fulfillment?page=0&size=${config.batchSize}&status=WAIT_TRANSPORT",
        )
        val mpsCreated = http.getJson(
            role,
            config.actor,
            runId,
            "/api/multi-package-shipment?page=0&size=${config.batchSize}&status=CREATED",
        )
        val mpsInTransit = http.getJson(
            role,
            config.actor,
            runId,
            "/api/multi-package-shipment?page=0&size=${config.batchSize}&status=IN_TRANSIT",
        )

        mpsInTransit.path("content").forEach { node ->
            val code = node.path("shipmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask("MULTI_SHIPMENT", code, "mps.deliver_all", "IN_TRANSIT", "COMPLETED", payload = node),
                )
            }
        }
        mpsCreated.path("content").forEach { node ->
            val code = node.path("shipmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask("MULTI_SHIPMENT", code, "mps.dispatch", "CREATED", "IN_TRANSIT", payload = node),
                )
            }
        }
        waitTransportTfs.path("content").forEach { node ->
            val code = node.path("fulfillmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        "TRANSFER_FULFILLMENT",
                        code,
                        "transfer_fulfillment.dispatch",
                        "WAIT_TRANSPORT",
                        "IN_TRANSIT",
                        payload = node,
                    ),
                )
            }
        }
        processingTfs.path("content").forEach { node ->
            val code = node.path("fulfillmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        "TRANSFER_FULFILLMENT",
                        code,
                        "transfer_fulfillment.pack",
                        "WAREHOUSE_PROCESSING",
                        "WAIT_TRANSPORT",
                        payload = node,
                    ),
                )
            }
        }
        pendingTfs.path("content").forEach { node ->
            val code = node.path("fulfillmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        "TRANSFER_FULFILLMENT",
                        code,
                        "transfer_fulfillment.dispatch_to_warehouse",
                        "PENDING",
                        "WAREHOUSE_PROCESSING",
                        payload = node,
                    ),
                )
            }
        }
        confirmedTos.path("content").forEach { node ->
            val code = node.path("transferOrderCode").asText("")
            if (code.isNotBlank() && node.path("fulfillmentCode").isNull) {
                tasks.add(
                    PendingTask(
                        "TRANSFER_ORDER_TO_FULFILL",
                        code,
                        "transfer_fulfillment.create",
                        "CONFIRMED",
                        "PENDING",
                        refCodes = mapOf("transferOrder" to code),
                        payload = node,
                    ),
                )
            }
        }

        val total = confirmedTos.path("total").asLong(0L) +
            pendingTfs.path("total").asLong(0L) +
            processingTfs.path("total").asLong(0L) +
            waitTransportTfs.path("total").asLong(0L) +
            mpsCreated.path("total").asLong(0L) +
            mpsInTransit.path("total").asLong(0L)
        return PollResult(backlog = total, tasks = tasks.take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "transfer_fulfillment.create" -> {
                val tfCode = "DEMO-TF-${UUID.randomUUID().toString().take(8).uppercase()}"
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment",
                    mapOf("fulfillmentCode" to tfCode, "memberOrderCodes" to listOf(task.docCode)),
                ).path("status").asText()
            }
            "transfer_fulfillment.dispatch_to_warehouse" ->
                http.putJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment/code/${task.docCode}/dispatch-to-warehouse",
                ).path("status").asText()
            "transfer_fulfillment.pack" -> {
                val orders = http.getJson(role, config.actor, runId, "/api/transfer-fulfillment/code/${task.docCode}/orders")
                val firstOrder = orders.firstOrNull() ?: return null
                val toCode = firstOrder.path("transferOrderCode").asText("")
                val items = firstOrder.path("items").mapNotNull { item ->
                    val sku = item.path("skuCode").asText("")
                    val qty = item.path("quantity").asInt(0)
                    if (sku.isBlank() || qty <= 0) null else mapOf("skuCode" to sku, "quantity" to qty)
                }
                if (items.isEmpty()) return null
                val boxCode = "DEMO-BOX-${UUID.randomUUID().toString().take(8).uppercase()}"
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment/code/${task.docCode}/boxes",
                    mapOf("boxCode" to boxCode, "items" to items, "packForOrderCode" to toCode),
                )
                http.putJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment/code/${task.docCode}/boxes/$boxCode/measurements",
                    mapOf(
                        "weight" to BigDecimal("2.5"),
                        "length" to BigDecimal("30"),
                        "width" to BigDecimal("20"),
                        "height" to BigDecimal("15"),
                    ),
                )
                http.putJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment/code/${task.docCode}/complete-packing",
                ).path("status").asText()
            }
            "transfer_fulfillment.dispatch" -> {
                val boxes = task.payload.path("boxes").mapNotNull {
                    it.path("boxCode").asText("").takeIf(String::isNotBlank)
                }
                if (boxes.isEmpty()) return null
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/transfer-fulfillment/code/${task.docCode}/dispatch",
                    mapOf(
                        "boxCodes" to boxes,
                        "channelCode" to props.channelCode,
                        "destinationCountry" to props.destinationCountry,
                        "destinationZone" to props.destinationZone,
                    ),
                ).path("status").asText()
            }
            "mps.dispatch" ->
                http.putJson(role, config.actor, runId, "/api/multi-package-shipment/code/${task.docCode}/dispatch")
                    .path("status").asText()
            "mps.deliver_all" -> {
                val boxes = task.payload.path("boxes")
                var lastStatus: String? = null
                boxes.forEach { box ->
                    val status = box.path("status").asText("")
                    val boxCode = box.path("boxCode").asText("")
                    if (boxCode.isNotBlank() && status != "DELIVERED") {
                        lastStatus = http.putJson(
                            role,
                            config.actor,
                            runId,
                            "/api/multi-package-shipment/code/${task.docCode}/deliver-box",
                            mapOf("boxCode" to boxCode),
                        ).path("status").asText()
                    }
                }
                lastStatus
            }
            else -> null
        }
    }
}
