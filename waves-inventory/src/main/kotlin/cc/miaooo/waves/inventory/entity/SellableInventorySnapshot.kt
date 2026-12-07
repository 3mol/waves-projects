package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.enum.SellableStockSource
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.LocalDateTime

@Entity
@Table(
    name = "sellable_inventory_snapshot",
    uniqueConstraints = [UniqueConstraint(name = "uk_sellable_snapshot_shop_platform_sku", columnNames = ["shop_code", "platform_sku"])],
)
class SellableInventorySnapshot : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "platform_sku", nullable = false, length = 255)
    var platformSku: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.AMAZON

    @Enumerated(EnumType.STRING)
    @Column(name = "sellable_source", nullable = false, length = 32)
    var sellableSource: SellableStockSource = SellableStockSource.CENTRAL

    @Column(name = "scope_key", nullable = false, length = 255)
    var scopeKey: String = ""

    @Column(name = "base_qty", nullable = false)
    var baseQty: Int = 0

    @Column(name = "safety_stock", nullable = false)
    var safetyStock: Int = 0

    @Column(name = "sellable_qty", nullable = false)
    var sellableQty: Int = 0

    @Column(name = "last_dispatched_qty")
    var lastDispatchedQty: Int? = null

    @Column(name = "report_version", nullable = false)
    var reportVersion: Long = 0L

    @Column(name = "last_calculated_at", nullable = false)
    var lastCalculatedAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "last_dispatched_at")
    var lastDispatchedAt: LocalDateTime? = null
}
