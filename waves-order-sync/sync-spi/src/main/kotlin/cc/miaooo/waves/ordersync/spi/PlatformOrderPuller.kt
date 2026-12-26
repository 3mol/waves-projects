package cc.miaooo.waves.ordersync.spi

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime

data class RawExternalOrder(
    val externalOrderId: String,
    val externalCreatedAt: Instant? = null,
    val externalUpdatedAt: Instant? = null,
    val rawPayloadJson: String,
    val statusHint: String? = null,
    val paymentStatusHint: String? = null,
)

data class OrderPullBatch(
    val documents: List<RawExternalOrder>,
    val nextCursor: SyncCursor? = null,
    val hasMore: Boolean = false,
)

data class ExternalOrderItem(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val externalLineItemId: String? = null,
)

data class ExternalOrder(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val currencyCode: String? = null,
    val items: List<ExternalOrderItem>,
    val placedAt: LocalDateTime,
)

sealed interface OrderMapResult {
    data class Mapped(val order: ExternalOrder) : OrderMapResult
    data class Skipped(val reason: String) : OrderMapResult
}

/**
 * 核心能力 SPI 2：获取外部平台订单（内置纯函数 `mapDocument` 供在线单事务与离线重放共用）。
 */
interface PlatformOrderPuller : PlatformAdapterPort {
    override val shopCode: String
    val adapterKey: String
    val mapperVersion: Int

    fun pullOrders(cursor: SyncCursor?, limit: Int): OrderPullBatch

    fun mapDocument(shopCode: String, rawPayloadJson: String): OrderMapResult
}
