package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.LogicalStockMode
import cc.miaooo.waves.common.enum.SellableStockSource
import jakarta.validation.constraints.Min
import java.math.BigDecimal
import java.time.LocalDateTime

data class UpsertShopInventoryRuleRequest(
    val logicalStockMode: LogicalStockMode = LogicalStockMode.DISABLED,
    val shareRatio: BigDecimal = BigDecimal.ZERO,
    val sellableSource: SellableStockSource = SellableStockSource.CENTRAL,
    val warehouseRegions: List<String> = emptyList(),
    val warehouseCodes: List<String> = emptyList(),
    @field:Min(value = 0, message = "安全库存不能小于 0")
    val safetyStock: Int = 0,
    val reportEnabled: Boolean = false,
)

data class ShopInventoryRuleResponse(
    val id: Long?,
    val shopCode: String,
    val logicalStockMode: LogicalStockMode,
    val shareRatio: BigDecimal,
    val sellableSource: SellableStockSource,
    val warehouseRegions: List<String>,
    val warehouseCodes: List<String>,
    val safetyStock: Int,
    val reportEnabled: Boolean,
    val configured: Boolean,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)
