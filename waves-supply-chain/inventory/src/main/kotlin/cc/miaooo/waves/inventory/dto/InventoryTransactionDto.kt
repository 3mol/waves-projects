package cc.miaooo.waves.inventory.dto

import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import java.time.LocalDateTime

data class InventoryTransactionResponse(
    val id: Long?,
    val warehouseCode: String,
    val skuCode: String,
    val txType: InventoryTxType,
    val qtyType: InventoryQtyType,
    val quantity: Int,
    val balanceBefore: Int,
    val balanceAfter: Int,
    val referenceCode: String,
    val referenceType: String,
    val createdAt: LocalDateTime
)
