package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table

@Entity
@Table(
    name = "inventory_transaction",
    indexes = [
        Index(name = "idx_inv_tx_key", columnList = "warehouse_code,sku_code"),
        Index(name = "idx_inv_tx_ref", columnList = "reference_code"),
    ],
)
class InventoryTransaction : BaseEntity() {

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "tx_type", nullable = false)
    var txType: InventoryTxType = InventoryTxType.ADJUSTMENT

    @Enumerated(EnumType.STRING)
    @Column(name = "qty_type", nullable = false)
    var qtyType: InventoryQtyType = InventoryQtyType.AVAILABLE

    @Column(nullable = false)
    var quantity: Int = 0

    @Column(name = "balance_before", nullable = false)
    var balanceBefore: Int = 0

    @Column(name = "balance_after", nullable = false)
    var balanceAfter: Int = 0

    @Column(name = "reference_code", nullable = false)
    var referenceCode: String = ""

    @Column(name = "reference_type", nullable = false)
    var referenceType: String = ""
}
