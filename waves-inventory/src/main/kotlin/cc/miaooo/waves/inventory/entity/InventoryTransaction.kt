package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType

class InventoryTransaction : BaseEntity() {

    var warehouseCode: String = ""

    var skuCode: String = ""

    var txType: InventoryTxType = InventoryTxType.ADJUSTMENT

    var qtyType: InventoryQtyType = InventoryQtyType.AVAILABLE

    var quantity: Int = 0

    var balanceBefore: Int = 0

    var balanceAfter: Int = 0

    var referenceCode: String = ""

    var referenceType: String = ""
}
