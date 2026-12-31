package cc.miaooo.waves.inventory.dto

data class InventoryResponse(
    val id: Long?,
    val warehouseCode: String,
    val skuCode: String,
    val availableQty: Int,
    val lockedQty: Int,
    val inTransitQty: Int,
    val unavailableQty: Int,
    val totalQty: Int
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
