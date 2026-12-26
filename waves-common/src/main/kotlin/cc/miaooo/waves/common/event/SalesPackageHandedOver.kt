package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform
import java.time.LocalDateTime

/**
 * 销售包裹交接物流事件（`waves-order` 经 Outbox 发布，`waves-order-sync` 消费并回传外部平台跟踪号）。
 * Topic = `SalesPackageHandedOver`，Key = `$shopCode:$packageCode`。
 */
class SalesPackageHandedOver(
    override val aggregateId: String,
    override val payload: SalesPackageHandedOverPayload,
) : DomainEvent<String, SalesPackageHandedOverPayload>()

data class HandedOverItemPayload(
    val platformSku: String,
    val productSku: String,
    val quantity: Int,
)

data class SalesPackageHandedOverPayload(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val fulfillmentOrderCode: String,
    val packageCode: String,
    val shipmentCode: String,
    val channelCode: String,
    val trackingNo: String,
    val handedOverAt: LocalDateTime,
    val items: List<HandedOverItemPayload>,
)
