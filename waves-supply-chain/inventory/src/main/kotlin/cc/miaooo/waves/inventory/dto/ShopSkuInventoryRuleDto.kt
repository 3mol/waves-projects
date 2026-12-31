package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.LogicalStockMode
import jakarta.validation.constraints.Min
import java.math.BigDecimal
import java.time.LocalDateTime

data class UpsertShopSkuInventoryRuleRequest(
    val modeOverride: LogicalStockMode? = null,
    @field:Min(value = 0, message = "独占配额不能小于 0")
    val exclusiveQuota: Int? = null,
    @field:Min(value = 0, message = "独占优先级不能小于 0")
    val exclusivePriority: Int = 100,
    val shareRatioOverride: BigDecimal? = null,
    @field:Min(value = 0, message = "安全库存覆写不能小于 0")
    val safetyStockOverride: Int? = null,
    val reportEnabledOverride: Boolean? = null,
)

data class ShopSkuInventoryRuleResponse(
    val id: Long?,
    val shopCode: String,
    val skuCode: String,
    val modeOverride: LogicalStockMode?,
    val exclusiveQuota: Int?,
    val exclusivePriority: Int,
    val shareRatioOverride: BigDecimal?,
    val safetyStockOverride: Int?,
    val reportEnabledOverride: Boolean?,
    val createdAt: LocalDateTime?,
    val updatedAt: LocalDateTime?,
)
