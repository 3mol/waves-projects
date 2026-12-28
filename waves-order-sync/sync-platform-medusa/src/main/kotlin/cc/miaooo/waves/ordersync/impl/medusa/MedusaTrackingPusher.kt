package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.MultiShopAdapterPort
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformTrackingPusher
import cc.miaooo.waves.ordersync.spi.PushTrackingCommand
import cc.miaooo.waves.ordersync.spi.TrackingPushReceipt
import cc.miaooo.waves.ordersync.spi.TrackingWriteStage
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Medusa v2 物流跟踪号回写适配器（两步协议 + 双重幂等）：
 * 1. 查询订单详情与既有 `fulfillments`（按 `existingExternalFulfillmentId` 或 `metadata.waves_package_code` 断点续传）；
 * 2. 若已存在含同 `tracking_number` 且 `shipped_at != null` 的 Fulfillment，直接幂等返回 `SHIPPED`；
 * 3. 未创建 Fulfillment 则先调用 `POST /admin/orders/{id}/fulfillments`，再调用 `POST .../shipments` 写入 `labels[].tracking_number`。
 */
@Component
class MedusaTrackingPusher(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
    private val configResolver: MedusaShopConfigResolver = MedusaShopConfigResolver(props),
) : PlatformTrackingPusher, MultiShopAdapterPort {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        client: MedusaAdminClient,
        configResolver: MedusaShopConfigResolver,
    ) : this(props, client, jacksonObjectMapper(), configResolver)

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT

    override val enabled: Boolean
        get() = configResolver.isAdapterEnabled(props.trackingPushEnabled)

    override val adapterName: String = "MedusaTrackingPusher"

    override val shopCode: String
        get() = props.shopCode.trim().uppercase()

    override fun activeShopCodes(): List<String> = configResolver.activeShopCodes(props.trackingPushEnabled)

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.supports(platform, shopCode)

    override fun isEnabledFor(platform: SalesPlatform, shopCode: String): Boolean =
        configResolver.isEnabledFor(platform, shopCode, props.trackingPushEnabled)

    override fun pushTracking(command: PushTrackingCommand): TrackingPushReceipt {
        val conn = configResolver.resolveConnection(command.shopCode)
            ?: throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_API_KEY_BLANK",
                message = "Medusa apiKey 未配置或店铺未授权，无法回写物流单号: shop=${command.shopCode}",
            )
        return MedusaConnectionContext.withConnection(conn.baseUrl, conn.apiKey) {
            pushTrackingWithContext(command)
        }
    }

    private fun pushTrackingWithContext(command: PushTrackingCommand): TrackingPushReceipt {
        val orderId = command.platformOrderNo.trim()
        val rawOrder = callMedusa(adapterName, "查询订单详情") {
            client.getOrderRaw(orderId, ORDER_DETAIL_FIELDS)
        }
        val orderNode = unwrapOrderNode(rawOrder)
        val status = orderNode.path("status").asText("").trim().lowercase()
        if (status == "canceled") {
            throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_ORDER_CANCELLED",
                message = "Medusa 订单已取消，无法回写物流单号: $orderId",
            )
        }

        val existingFulfillment = findExistingFulfillment(
            fulfillments = orderNode.path("fulfillments"),
            existingFulfillmentId = command.existingExternalFulfillmentId,
            packageCode = command.packageCode,
        )

        if (existingFulfillment != null) {
            val existingId = existingFulfillment.path("id").asText("").trim()
            if (isAlreadyShippedWithTracking(existingFulfillment, command.trackingNo)) {
                return TrackingPushReceipt(
                    adapterName = adapterName,
                    externalFulfillmentId = existingId,
                    externalShipmentId = existingId,
                    stage = TrackingWriteStage.SHIPPED,
                    message = "Medusa 物流单号已回写（幂等跳过）: ${command.trackingNo}",
                )
            }
            val shipItems = extractFulfillmentItems(existingFulfillment)
            val trackingUrl = resolveTrackingUrl(command)
            callMedusa(adapterName, "创建运单 Shipment") {
                client.createOrderShipment(orderId, existingId, buildShipmentBody(shipItems, command.trackingNo, trackingUrl))
            }
            return TrackingPushReceipt(
                adapterName = adapterName,
                externalFulfillmentId = existingId,
                externalShipmentId = existingId,
                stage = TrackingWriteStage.SHIPPED,
                message = "Medusa 断点续传已回写跟踪号: ${command.trackingNo}",
            )
        }

        // 第 1 步：创建 Fulfillment
        val matchedItems = matchOrderItems(orderNode.path("items"), command)
        if (matchedItems.isEmpty()) {
            throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_LINE_ITEM_NOT_FOUND",
                message = "Medusa 订单 $orderId 未匹配到可履约商品行（package=${command.packageCode}）",
            )
        }
        val fulBody = linkedMapOf<String, Any?>(
            "items" to matchedItems,
            "metadata" to linkedMapOf(
                "waves_package_code" to command.packageCode,
                "waves_shipment_code" to command.shipmentCode,
                "waves_sales_order_code" to command.salesOrderCode,
            ),
        )
        val locationId = props.locationId.trim()
        if (locationId.isNotEmpty()) {
            fulBody["location_id"] = locationId
        }
        val fulRaw = callMedusa(adapterName, "创建 Fulfillment") {
            client.createOrderFulfillment(orderId, fulBody)
        }
        val fulfillmentId = extractCreatedFulfillmentId(fulRaw, command.packageCode)
            ?: throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_FULFILLMENT_ID_MISSING",
                message = "Medusa 创建 Fulfillment 后响应缺少 id: orderId=$orderId, package=${command.packageCode}",
            )

        // 第 2 步：创建 Shipment 并写入 tracking_number
        val trackingUrl = resolveTrackingUrl(command)
        callMedusa(adapterName, "创建运单 Shipment") {
            client.createOrderShipment(orderId, fulfillmentId, buildShipmentBody(matchedItems, command.trackingNo, trackingUrl))
        }
        return TrackingPushReceipt(
            adapterName = adapterName,
            externalFulfillmentId = fulfillmentId,
            externalShipmentId = fulfillmentId,
            stage = TrackingWriteStage.SHIPPED,
            message = "Medusa 两步回写成功（fulfillment=$fulfillmentId, tracking=${command.trackingNo}）",
        )
    }

    private fun unwrapOrderNode(rawJson: String): JsonNode {
        val root = objectMapper.readTree(rawJson)
        val order = root.path("order")
        return if (order.isObject) order else root
    }

    private fun findExistingFulfillment(
        fulfillments: JsonNode,
        existingFulfillmentId: String?,
        packageCode: String,
    ): JsonNode? {
        if (!fulfillments.isArray) return null
        val active = fulfillments.filter { f ->
            val canceledAt = f.path("canceled_at")
            canceledAt.isMissingNode || canceledAt.isNull || canceledAt.asText("").isBlank()
        }
        val targetId = existingFulfillmentId?.trim().orEmpty()
        if (targetId.isNotEmpty()) {
            val byId = active.firstOrNull { it.path("id").asText("").trim() == targetId }
            if (byId != null) return byId
        }
        return active.firstOrNull {
            it.path("metadata").path("waves_package_code").asText("").trim() == packageCode.trim()
        }
    }

    private fun isAlreadyShippedWithTracking(fulfillment: JsonNode, trackingNo: String): Boolean {
        val shippedAt = fulfillment.path("shipped_at")
        val hasShippedAt = !shippedAt.isMissingNode && !shippedAt.isNull && shippedAt.asText("").isNotBlank()
        if (!hasShippedAt) return false
        val labels = fulfillment.path("labels")
        if (!labels.isArray) return false
        val expected = trackingNo.trim()
        return labels.any { it.path("tracking_number").asText("").trim() == expected }
    }

    private fun matchOrderItems(orderItems: JsonNode, command: PushTrackingCommand): List<Map<String, Any>> {
        if (!orderItems.isArray) return emptyList()
        val remainingById = LinkedHashMap<String, Pair<String, Int>>()
        for (item in orderItems) {
            val id = item.path("id").asText("").trim()
            val sku = item.path("variant_sku").asText("").trim()
            val qty = item.path("quantity").asInt(0)
            if (id.isNotEmpty() && sku.isNotEmpty() && qty > 0) {
                remainingById[id] = sku to qty
            }
        }
        val result = mutableListOf<Map<String, Any>>()
        for (req in command.items) {
            var needed = req.quantity
            if (needed <= 0) continue
            val sku = req.platformSku.trim()
            for ((id, entry) in remainingById.entries.toList()) {
                if (needed <= 0) break
                if (entry.first == sku && entry.second > 0) {
                    val take = minOf(needed, entry.second)
                    result.add(mapOf("id" to id, "quantity" to take))
                    remainingById[id] = entry.first to (entry.second - take)
                    needed -= take
                }
            }
        }
        return result
    }

    private fun extractFulfillmentItems(fulfillment: JsonNode): List<Map<String, Any>> {
        val items = fulfillment.path("items")
        if (!items.isArray) return emptyList()
        return items.mapNotNull { item ->
            val lineItemId = item.path("line_item_id").asText("").trim()
                .ifEmpty { item.path("id").asText("").trim() }
            val qty = item.path("quantity").asInt(0)
            if (lineItemId.isNotEmpty() && qty > 0) {
                mapOf("id" to lineItemId, "quantity" to qty)
            } else {
                null
            }
        }
    }

    private fun extractCreatedFulfillmentId(rawJson: String, packageCode: String): String? {
        if (rawJson.isBlank()) return null
        val root = runCatching { objectMapper.readTree(rawJson) }.getOrNull() ?: return null
        val fulfillments = root.path("order").path("fulfillments")
        if (fulfillments.isArray && !fulfillments.isEmpty) {
            val matched = fulfillments.firstOrNull {
                it.path("metadata").path("waves_package_code").asText("").trim() == packageCode.trim()
            } ?: fulfillments.last()
            val id = matched.path("id").asText("").trim()
            if (id.isNotEmpty()) return id
        }
        val directId = root.path("fulfillment").path("id").asText("").trim()
        return directId.ifEmpty { null }
    }

    private fun resolveTrackingUrl(command: PushTrackingCommand): String {
        val explicit = command.trackingUrl?.trim().orEmpty()
        if (explicit.isNotEmpty()) return explicit
        val template = props.trackingUrlTemplate.trim()
        if (template.isEmpty()) return ""
        return template
            .replace("{trackingNo}", command.trackingNo.trim())
            .replace("{channelCode}", command.channelCode.trim())
    }

    private fun buildShipmentBody(
        items: List<Map<String, Any>>,
        trackingNo: String,
        trackingUrl: String,
    ): Map<String, Any> = linkedMapOf(
        "items" to items,
        "labels" to listOf(
            linkedMapOf(
                "tracking_number" to trackingNo.trim(),
                "tracking_url" to trackingUrl,
                "label_url" to "",
            ),
        ),
    )

    companion object {
        const val ORDER_DETAIL_FIELDS =
            "id,status,fulfillment_status,*items,*fulfillments,*fulfillments.items,*fulfillments.labels"
    }
}
