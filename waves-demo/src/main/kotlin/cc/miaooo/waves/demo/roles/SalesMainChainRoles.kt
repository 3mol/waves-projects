package cc.miaooo.waves.demo.roles

import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.config.RoleConfig
import com.fasterxml.jackson.databind.JsonNode
import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class PendingTask(
    val docType: String,
    val docCode: String,
    val action: String,
    val fromStatus: String,
    val toStatus: String,
    val refCodes: Map<String, String> = emptyMap(),
    val payload: JsonNode,
)

data class PollResult(
    val backlog: Long,
    val tasks: List<PendingTask>,
)

interface RoleHandler {
    val role: String
    fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult
    fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String?
}

/**
 * 审单员：SalesOrder PENDING -> CONFIRMED (或按 cancelRate 取消)。
 */
@Component
class OrderReviewerRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "order_reviewer"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val page = http.getJson(
            role,
            config.actor,
            runId,
            "/api/sales-order?page=0&size=${config.batchSize}&status=PENDING&shopCode=${props.shopCode}",
        )
        val content = page.path("content")
        val total = page.path("total").asLong(content.size().toLong())
        val tasks = content.mapNotNull { node ->
            val code = node.path("salesOrderCode").asText("")
            if (code.isBlank()) return@mapNotNull null
            val cancel = config.cancelRate > 0.0 && ThreadLocalRandom.current().nextDouble() < config.cancelRate
            PendingTask(
                docType = "SALES_ORDER",
                docCode = code,
                action = if (cancel) "sales_order.cancel" else "sales_order.confirm",
                fromStatus = "PENDING",
                toStatus = if (cancel) "CANCELLED" else "CONFIRMED",
                payload = node,
            )
        }
        return PollResult(backlog = total, tasks = tasks)
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        val op = if (task.action.endsWith(".cancel")) "cancel" else "confirm"
        val resp = http.putJson(role, config.actor, runId, "/api/sales-order/code/${task.docCode}/$op")
        return resp.path("status").takeIf { !it.isMissingNode }?.asText()
    }
}

/**
 * 拣货员：CONFIRMED SalesOrder -> 创建 FulfillmentOrder；PENDING FulfillmentOrder -> PICKING。
 */
@Component
class PickerRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "picker"
    private val soPageCursor = AtomicInteger(0)
    private val lastSoTotal = AtomicLong(0L)

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val totalPages = ((lastSoTotal.get() + config.batchSize - 1) / config.batchSize).coerceAtLeast(1L).toInt()
        val page = Math.floorMod(soPageCursor.getAndIncrement(), totalPages)
        val confirmedOrders = http.getJson(
            role,
            config.actor,
            runId,
            "/api/sales-order?page=$page&size=${config.batchSize}&status=CONFIRMED&shopCode=${props.shopCode}",
        )
        lastSoTotal.set(confirmedOrders.path("total").asLong(0L))
        val pendingFulfillments = http.getJson(
            role,
            config.actor,
            runId,
            "/api/fulfillment-order?page=0&size=${config.batchSize}&status=PENDING",
        )
        val soTasks = confirmedOrders.path("content").mapNotNull { node ->
            val code = node.path("salesOrderCode").asText("")
            val items = node.path("items")
            if (code.isBlank() || !items.isArray || items.isEmpty) return@mapNotNull null
            PendingTask(
                docType = "SALES_ORDER_TO_FULFILL",
                docCode = code,
                action = "fulfillment.create",
                fromStatus = "CONFIRMED",
                toStatus = "PENDING",
                refCodes = mapOf("salesOrder" to code),
                payload = node,
            )
        }
        val foTasks = pendingFulfillments.path("content").mapNotNull { node ->
            val code = node.path("fulfillmentOrderCode").asText("")
            if (code.isBlank()) return@mapNotNull null
            val so = node.path("salesOrderCode").asText("")
            PendingTask(
                docType = "FULFILLMENT",
                docCode = code,
                action = "fulfillment.pick",
                fromStatus = "PENDING",
                toStatus = "PICKING",
                refCodes = if (so.isNotBlank()) mapOf("salesOrder" to so) else emptyMap(),
                payload = node,
            )
        }
        val total = confirmedOrders.path("total").asLong(soTasks.size.toLong()) +
            pendingFulfillments.path("total").asLong(foTasks.size.toLong())
        return PollResult(backlog = total, tasks = (foTasks + soTasks).take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "fulfillment.create" -> {
                val foCode = "DEMO-FO-${UUID.randomUUID().toString().take(8).uppercase()}"
                val items = task.payload.path("items").mapNotNull { item ->
                    val sku = item.path("productSku").asText("")
                    val qty = item.path("quantity").asInt(0)
                    if (sku.isBlank() || qty <= 0) null else mapOf("skuCode" to sku, "quantity" to qty)
                }
                if (items.isEmpty()) return null
                val resp = http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/fulfillment-order",
                    mapOf(
                        "fulfillmentOrderCode" to foCode,
                        "salesOrderCode" to task.docCode,
                        "warehouseCode" to props.warehouseCode,
                        "items" to items,
                    ),
                )
                resp.path("status").takeIf { !it.isMissingNode }?.asText()
            }
            "fulfillment.pick" -> {
                val resp = http.putJson(role, config.actor, runId, "/api/fulfillment-order/code/${task.docCode}/pick")
                resp.path("status").takeIf { !it.isMissingNode }?.asText()
            }
            else -> null
        }
    }
}

/**
 * 打包交接员：PICKING FulfillmentOrder -> 创建 Package；CREATED -> PACKED；PACKED -> HANDED_OVER（自动确认出库+建运单）。
 */
@Component
class PackerRole(
    private val props: DemoProperties,
) : RoleHandler {
    override val role: String = "packer"
    private val packagedFulfillments = ConcurrentHashMap.newKeySet<String>()

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val pickingFos = http.getJson(
            role,
            config.actor,
            runId,
            "/api/fulfillment-order?page=0&size=${config.batchSize}&status=PICKING",
        )
        val createdPkgs = http.getJson(
            role,
            config.actor,
            runId,
            "/api/package?page=0&size=${config.batchSize}&status=CREATED",
        )
        val packedPkgs = http.getJson(
            role,
            config.actor,
            runId,
            "/api/package?page=0&size=${config.batchSize}&status=PACKED",
        )

        val handoverTasks = packedPkgs.path("content").mapNotNull { node ->
            val code = node.path("packageCode").asText("")
            if (code.isBlank()) return@mapNotNull null
            val fo = node.path("fulfillmentOrderCode").asText("")
            PendingTask(
                docType = "PACKAGE",
                docCode = code,
                action = "package.handover",
                fromStatus = "PACKED",
                toStatus = "HANDED_OVER",
                refCodes = if (fo.isNotBlank()) mapOf("fulfillmentOrder" to fo) else emptyMap(),
                payload = node,
            )
        }
        val packTasks = createdPkgs.path("content").mapNotNull { node ->
            val code = node.path("packageCode").asText("")
            if (code.isBlank()) return@mapNotNull null
            val fo = node.path("fulfillmentOrderCode").asText("")
            PendingTask(
                docType = "PACKAGE",
                docCode = code,
                action = "package.pack",
                fromStatus = "CREATED",
                toStatus = "PACKED",
                refCodes = if (fo.isNotBlank()) mapOf("fulfillmentOrder" to fo) else emptyMap(),
                payload = node,
            )
        }
        val existingPackageFoCodes = (createdPkgs.path("content").toList() + packedPkgs.path("content").toList())
            .mapNotNull { it.path("fulfillmentOrderCode").asText("").takeIf(String::isNotBlank) }
            .toSet()
        val createPkgTasks = pickingFos.path("content").mapNotNull { node ->
            val code = node.path("fulfillmentOrderCode").asText("")
            val items = node.path("items")
            if (code.isBlank() || !items.isArray || items.isEmpty ||
                code in existingPackageFoCodes || code in packagedFulfillments
            ) return@mapNotNull null
            PendingTask(
                docType = "FULFILLMENT_TO_PACKAGE",
                docCode = code,
                action = "package.create",
                fromStatus = "PICKING",
                toStatus = "CREATED",
                refCodes = mapOf("fulfillmentOrder" to code),
                payload = node,
            )
        }

        val total = pickingFos.path("total").asLong(createPkgTasks.size.toLong()) +
            createdPkgs.path("total").asLong(packTasks.size.toLong()) +
            packedPkgs.path("total").asLong(handoverTasks.size.toLong())
        return PollResult(backlog = total, tasks = (handoverTasks + packTasks + createPkgTasks).take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "package.create" -> {
                val pkgCode = "DEMO-PKG-${UUID.randomUUID().toString().take(8).uppercase()}"
                val items = task.payload.path("items").mapNotNull { item ->
                    val sku = item.path("skuCode").asText("")
                    val qty = item.path("quantity").asInt(0)
                    if (sku.isBlank() || qty <= 0) null else mapOf("skuCode" to sku, "quantity" to qty)
                }
                if (items.isEmpty()) return null
                val resp = http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/package",
                    mapOf(
                        "packageCode" to pkgCode,
                        "fulfillmentOrderCode" to task.docCode,
                        "items" to items,
                    ),
                )
                if (packagedFulfillments.size > 5_000) {
                    packagedFulfillments.clear()
                }
                packagedFulfillments.add(task.docCode)
                resp.path("status").takeIf { !it.isMissingNode }?.asText()
            }
            "package.pack" -> {
                val resp = http.putJson(role, config.actor, runId, "/api/package/code/${task.docCode}/pack")
                resp.path("status").takeIf { !it.isMissingNode }?.asText()
            }
            "package.handover" -> {
                val resp = http.putJson(
                    role,
                    config.actor,
                    runId,
                    "/api/package/code/${task.docCode}/handover",
                    mapOf(
                        "channelCode" to props.channelCode,
                        "destinationCountry" to props.destinationCountry,
                        "destinationZone" to props.destinationZone,
                    ),
                )
                resp.path("status").takeIf { !it.isMissingNode }?.asText()
            }
            else -> null
        }
    }
}

/**
 * 承运商：Shipment CREATED -> LABEL_PRINTED -> PICKED_UP -> (EXCEPTION 或 complete)。
 */
@Component
class CarrierRole : RoleHandler {
    override val role: String = "carrier"

    override fun poll(config: RoleConfig, runId: String, http: RoleHttpClient): PollResult {
        val created = http.getJson(role, config.actor, runId, "/api/shipment?page=0&size=${config.batchSize}&status=CREATED")
        val printed = http.getJson(role, config.actor, runId, "/api/shipment?page=0&size=${config.batchSize}&status=LABEL_PRINTED")
        val pickedUp = http.getJson(role, config.actor, runId, "/api/shipment?page=0&size=${config.batchSize}&status=PICKED_UP")

        val tasks = mutableListOf<PendingTask>()
        pickedUp.path("content").forEach { node ->
            val code = node.path("shipmentCode").asText("")
            if (code.isNotBlank()) {
                val injectError = config.errorRate > 0.0 && ThreadLocalRandom.current().nextDouble() < config.errorRate
                tasks.add(
                    PendingTask(
                        docType = "SHIPMENT",
                        docCode = code,
                        action = if (injectError) "shipment.exception" else "shipment.complete",
                        fromStatus = "PICKED_UP",
                        toStatus = if (injectError) "EXCEPTION" else "COMPLETED",
                        refCodes = mapOf("package" to node.path("packageCode").asText("")),
                        payload = node,
                    ),
                )
            }
        }
        printed.path("content").forEach { node ->
            val code = node.path("shipmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "SHIPMENT",
                        docCode = code,
                        action = "shipment.pick_up",
                        fromStatus = "LABEL_PRINTED",
                        toStatus = "PICKED_UP",
                        refCodes = mapOf("package" to node.path("packageCode").asText("")),
                        payload = node,
                    ),
                )
            }
        }
        created.path("content").forEach { node ->
            val code = node.path("shipmentCode").asText("")
            if (code.isNotBlank()) {
                tasks.add(
                    PendingTask(
                        docType = "SHIPMENT",
                        docCode = code,
                        action = "shipment.print_label",
                        fromStatus = "CREATED",
                        toStatus = "LABEL_PRINTED",
                        refCodes = mapOf("package" to node.path("packageCode").asText("")),
                        payload = node,
                    ),
                )
            }
        }
        val total = created.path("total").asLong(0L) +
            printed.path("total").asLong(0L) +
            pickedUp.path("total").asLong(0L)
        return PollResult(backlog = total, tasks = tasks.take(config.batchSize))
    }

    override fun execute(task: PendingTask, config: RoleConfig, runId: String, http: RoleHttpClient): String? {
        return when (task.action) {
            "shipment.print_label" ->
                http.putJson(role, config.actor, runId, "/api/shipment/code/${task.docCode}/print-label")
                    .path("status").asText()
            "shipment.pick_up" ->
                http.putJson(role, config.actor, runId, "/api/shipment/code/${task.docCode}/pick-up")
                    .path("status").asText()
            "shipment.complete" -> {
                http.postJson(
                    role,
                    config.actor,
                    runId,
                    "/api/shipment/code/${task.docCode}/event",
                    mapOf("location" to "北京转运中心", "description" to "包裹已签收", "statusCode" to "DELIVERED"),
                )
                http.putJson(role, config.actor, runId, "/api/shipment/code/${task.docCode}/complete")
                    .path("status").asText()
            }
            "shipment.exception" ->
                http.putJson(
                    role,
                    config.actor,
                    runId,
                    "/api/shipment/code/${task.docCode}/exception",
                    mapOf("description" to "演示注入物流异常"),
                ).path("status").asText()
            else -> null
        }
    }
}
