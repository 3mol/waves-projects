package cc.miaooo.waves.ordersync

import cc.miaooo.waves.common.enum.SalesPlatform
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 平台订单的规范化表示（过渡兼容模型，后续 Step 2 将收敛至 `ExternalOrder`）。
 */
data class PlatformOrder(
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: SalesPlatform,
    val shopCode: String,
    val items: List<PlatformOrderItem>,
    val placedAt: LocalDateTime,
)

data class PlatformOrderItem(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
)
