package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.LogicalStockMode
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table

@Entity
@Table(name = "logical_inventory_flow")
class LogicalInventoryFlow : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "scope_key", nullable = false, length = 255)
    var scopeKey: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "logical_mode", nullable = false, length = 32)
    var logicalMode: LogicalStockMode = LogicalStockMode.DISABLED

    @Column(name = "qty_before", nullable = false)
    var qtyBefore: Int = 0

    @Column(name = "qty_after", nullable = false)
    var qtyAfter: Int = 0

    @Column(name = "delta", nullable = false)
    var delta: Int = 0

    @Column(name = "central_qty", nullable = false)
    var centralQty: Int = 0

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_reason", nullable = false, length = 64)
    var triggerReason: ChannelRecalcTriggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED

    @Column(name = "reference_code", length = 128)
    var referenceCode: String? = null
}
