package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.LogicalStockMode
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal

@Entity
@Table(
    name = "shop_sku_inventory_rule",
    uniqueConstraints = [UniqueConstraint(name = "uk_shop_sku_rule_shop_sku", columnNames = ["shop_code", "sku_code"])],
)
class ShopSkuInventoryRule : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "mode_override", length = 32)
    var modeOverride: LogicalStockMode? = null

    @Column(name = "exclusive_quota")
    var exclusiveQuota: Int? = null

    @Column(name = "exclusive_priority", nullable = false)
    var exclusivePriority: Int = 100

    @Column(name = "share_ratio_override", precision = 5, scale = 4)
    var shareRatioOverride: BigDecimal? = null

    @Column(name = "safety_stock_override")
    var safetyStockOverride: Int? = null

    @Column(name = "report_enabled_override")
    var reportEnabledOverride: Boolean? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
