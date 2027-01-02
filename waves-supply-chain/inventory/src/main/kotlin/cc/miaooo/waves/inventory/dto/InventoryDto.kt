package cc.miaooo.waves.inventory.dto

import java.time.LocalDateTime

data class InventoryResponse(
    val id: Long?,
    val warehouseCode: String,
    val skuCode: String,
    val availableQty: Int,
    val lockedQty: Int,
    val inTransitQty: Int,
    val unavailableQty: Int,
    val totalQty: Int,
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class QualityRequest(
    val warehouseCode: String,
    val skuCode: String,
    val quantity: Int,
    val referenceCode: String,
    val referenceType: String
)

data class AdjustmentRequest(
    val warehouseCode: String,
    val skuCode: String,
    val qtyType: String,
    val quantity: Int,
    val referenceCode: String,
    val referenceType: String
)
