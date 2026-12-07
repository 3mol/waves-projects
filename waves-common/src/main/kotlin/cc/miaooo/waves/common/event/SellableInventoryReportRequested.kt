package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource

/**
 * 平台可售库存上报请求事件（`waves-inventory` 发布，`waves-order-sync` 消费上报平台）。
 * Topic = `SellableInventoryReportRequested`，Key = `$shopCode:$platformSku`。
 */
class SellableInventoryReportRequested(
    override val aggregateId: String,
    override val payload: SellableInventoryReportRequestedPayload,
) : DomainEvent<String, SellableInventoryReportRequestedPayload>()

data class SellableInventoryReportRequestedPayload(
    val reportRequestId: String,
    val shopCode: String,
    val platformSku: String,
    val skuCode: String,
    val salesPlatform: SalesPlatform,
    val sellableQty: Int,
    val reportVersion: Long,
    val forceReport: Boolean = false,
    val sellableSource: SellableStockSource,
    val baseQty: Int,
    val safetyStock: Int,
    val triggerReason: ChannelRecalcTriggerReason,
)
