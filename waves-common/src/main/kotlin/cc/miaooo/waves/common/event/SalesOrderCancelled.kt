package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform
import java.time.LocalDateTime

/**
 * 销售订单取消事件（`waves-order` 经 Outbox 发布，`waves-order-sync` 消费并同步取消外部平台订单）。
 * Topic = `SalesOrderCancelled`，Key = `$shopCode:$salesOrderCode`。
 */
class SalesOrderCancelled(
    override val aggregateId: String,
    override val payload: SalesOrderCancelledPayload,
) : DomainEvent<String, SalesOrderCancelledPayload>()

data class SalesOrderCancelledPayload(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val reason: String? = null,
    val cancelledAt: LocalDateTime,
)
