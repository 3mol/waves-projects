package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.enum.SalesPlatform

/**
 * 销售订单未匹配商品事件（`waves-order` 落盘 `ABNORMAL` 单后发布，`waves-order-sync` 消费冷却防抖按需补拉）。
 * Topic = `SalesOrderSkuMissing`，Key = `$shopCode:$salesOrderCode`。
 */
class SalesOrderSkuMissing(
    override val aggregateId: String,
    override val payload: SalesOrderSkuMissingPayload,
) : DomainEvent<String, SalesOrderSkuMissingPayload>()

data class SalesOrderSkuMissingPayload(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val missingPlatformSkus: List<String>,
)
