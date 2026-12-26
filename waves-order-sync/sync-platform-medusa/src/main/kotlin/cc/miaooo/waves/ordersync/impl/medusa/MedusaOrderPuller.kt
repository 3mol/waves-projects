package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.ExternalOrder
import cc.miaooo.waves.ordersync.spi.ExternalOrderItem
import cc.miaooo.waves.ordersync.spi.OrderMapResult
import cc.miaooo.waves.ordersync.spi.OrderPullBatch
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.RawExternalOrder
import cc.miaooo.waves.ordersync.spi.SyncCursor
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

/**
 * Medusa v2 订单拉取器（实现 [PlatformOrderPuller]，替代旧 `MedusaOrderSynchronizer`）。
 * - 拉取原始 JSON 交由 `sync-app` 写入 PostgreSQL `JSONB`（`external_order_document`）；
 * - 内置纯函数 `mapDocument` 供在线单事务与离线 Replay 共用。
 */
@Component
class MedusaOrderPuller(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val mapper: MedusaOrderMapper,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
) : PlatformOrderPuller {

    private val log = LoggerFactory.getLogger(javaClass)

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
    override val enabled: Boolean get() = props.enabled
    override val adapterName: String = "MedusaOrderPuller"
    override val shopCode: String get() = props.shopCode.trim().uppercase()
    override val adapterKey: String get() = "medusa:orders:$shopCode"
    override val mapperVersion: Int = 1

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        this.platform == platform && shopCode.trim().equals(this.shopCode, ignoreCase = true)

    override fun pullOrders(cursor: SyncCursor?, limit: Int): OrderPullBatch {
        if (props.apiKey.isBlank()) {
            log.warn("medusa sync enabled but apiKey is blank — skipping tick")
            return OrderPullBatch(emptyList(), cursor, hasMore = false)
        }
        val querySince = cursor?.timestamp?.minusSeconds(props.lookbackSeconds.coerceAtLeast(0L))
        val pageSize = limit.coerceAtLeast(1)
        val maxPages = props.maxPagesPerTick.coerceAtLeast(1)

        val fetchedById = LinkedHashMap<String, RawExternalOrder>()
        var hasMore = false
        for (pageIdx in 0 until maxPages) {
            val offset = pageIdx * pageSize
            val rawList = try {
                client.listOrdersRaw(querySince, pageSize, offset)
            } catch (ex: Exception) {
                log.warn("fetch medusa orders failed (offset={}, since={}): {}", offset, querySince, ex.message)
                return OrderPullBatch(emptyList(), cursor, hasMore = false)
            }
            for (raw in rawList) {
                val parsed = parseRawOrder(raw) ?: continue
                fetchedById.putIfAbsent(parsed.externalOrderId, parsed)
            }
            if (rawList.size < pageSize) {
                hasMore = false
                break
            }
            hasMore = pageIdx == maxPages - 1
        }

        val documents = fetchedById.values.toList()
        val maxCursor = computeMaxCursor(cursor, documents)
        return OrderPullBatch(documents = documents, nextCursor = maxCursor, hasMore = hasMore)
    }

    override fun mapDocument(shopCode: String, rawPayloadJson: String): OrderMapResult {
        val dto = objectMapper.readValue(rawPayloadJson, MedusaOrderDto::class.java)
        if (dto.id.isBlank()) {
            return OrderMapResult.Skipped("订单 ID 为空")
        }
        if (dto.status.equals("canceled", ignoreCase = true)) {
            return OrderMapResult.Skipped("订单已取消（status=canceled）")
        }
        val allowed = props.allowedPaymentStatuses
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (allowed.isNotEmpty()) {
            val paymentStatus = dto.paymentStatus?.trim()?.lowercase().orEmpty()
            if (paymentStatus !in allowed) {
                return OrderMapResult.Skipped("支付状态不在允许集合内: ${dto.paymentStatus}")
            }
        }
        val items = dto.items.mapNotNull { item ->
            val sku = item.variantSku?.trim().orEmpty()
            val price = item.unitPrice
            if (sku.isEmpty() || item.quantity <= 0 || price == null || price < BigDecimal.ZERO) {
                null
            } else {
                ExternalOrderItem(
                    platformSku = sku,
                    quantity = item.quantity,
                    unitPrice = price.setScale(2, RoundingMode.HALF_UP),
                    externalLineItemId = item.id?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }
        if (items.isEmpty()) {
            return OrderMapResult.Skipped("订单无有效 SKU 商品明细")
        }
        val normalizedShop = shopCode.trim().uppercase()
        val orderProps = MedusaSyncProperties().apply {
            this.codePrefix = props.codePrefix
            this.shopCode = normalizedShop
            this.allowedPaymentStatuses = props.allowedPaymentStatuses
        }
        val legacy = mapper.toPlatformOrder(dto, orderProps)
            ?: return OrderMapResult.Skipped("订单映射返回空")
        return OrderMapResult.Mapped(
            ExternalOrder(
                salesOrderCode = legacy.salesOrderCode,
                platformOrderNo = legacy.platformOrderNo,
                salesPlatform = legacy.salesPlatform,
                shopCode = normalizedShop,
                currencyCode = dto.currencyCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
                items = items,
                placedAt = legacy.placedAt,
            ),
        )
    }

    private fun parseRawOrder(rawJson: String): RawExternalOrder? {
        val node = runCatching { objectMapper.readTree(rawJson) }.getOrNull() ?: return null
        val orderId = node.path("id").asText("").trim()
        if (orderId.isEmpty()) return null
        return RawExternalOrder(
            externalOrderId = orderId,
            externalCreatedAt = mapper.parseInstant(node.path("created_at").asText(null)),
            externalUpdatedAt = mapper.parseInstant(node.path("updated_at").asText(null)),
            rawPayloadJson = rawJson,
            statusHint = node.path("status").asText(null)?.trim()?.takeIf { it.isNotEmpty() },
            paymentStatusHint = node.path("payment_status").asText(null)?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun computeMaxCursor(existing: SyncCursor?, docs: List<RawExternalOrder>): SyncCursor? {
        var bestTs = existing?.timestamp
        var bestId = existing?.lastId
        for (doc in docs) {
            val ts = doc.externalCreatedAt ?: continue
            if (bestTs == null || ts > bestTs || (ts == bestTs && doc.externalOrderId > (bestId ?: ""))) {
                bestTs = ts
                bestId = doc.externalOrderId
            }
        }
        return if (bestTs != null) SyncCursor(timestamp = bestTs, lastId = bestId) else existing
    }
}
