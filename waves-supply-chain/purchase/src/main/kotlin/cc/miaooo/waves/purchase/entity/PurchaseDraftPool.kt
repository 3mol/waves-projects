package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDateTime

enum class PurchaseDraftPoolStatus {
    OPEN,
    CONVERTED,
    DISCARDED,
}

enum class PurchaseDraftSourceStatus {
    ACTIVE,
    CANCELLED,
}

/**
 * 采购草稿池临时单（非正式采购单）：
 * 按 `(supplierCode, currencyCode)` 聚合多笔销售订单或手工补货需求，
 * 确认转正时核查全部仓库可用库存并对高库存 SKU 进行二次确认告警。
 */
@Entity
@Table(
    name = "purchase_draft_pool",
    uniqueConstraints = [UniqueConstraint(columnNames = ["draft_code"])],
)
class PurchaseDraftPool : BaseEntity() {

    @Version
    @Column(nullable = false)
    var version: Long = 0

    @Column(name = "draft_code", nullable = false, length = 64)
    var draftCode: String = ""

    @Column(name = "supplier_code", nullable = false, length = 128)
    var supplierCode: String = ""

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var status: PurchaseDraftPoolStatus = PurchaseDraftPoolStatus.OPEN

    @Column(name = "converted_purchase_order_code", length = 128)
    var convertedPurchaseOrderCode: String? = null

    @Column(name = "converted_at")
    var convertedAt: LocalDateTime? = null

    @Column(nullable = false, columnDefinition = "TEXT")
    var remark: String = ""

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "draft_pool_id", nullable = false)
    var items: MutableList<PurchaseDraftPoolItem> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "draft_pool_id", nullable = false)
    var sources: MutableList<PurchaseDraftPoolSource> = mutableListOf()
}

@Entity
@Table(
    name = "purchase_draft_pool_item",
    uniqueConstraints = [UniqueConstraint(columnNames = ["draft_pool_id", "sku_code"])],
)
class PurchaseDraftPoolItem(
    @Column(name = "sku_code", nullable = false, length = 128)
    var skuCode: String = "",

    @Column(name = "demand_quantity", nullable = false)
    var demandQuantity: Int = 0,

    @Column(name = "planned_quantity", nullable = false)
    var plannedQuantity: Int = 0,

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO,

    @Column(name = "min_order_quantity", nullable = false)
    var minOrderQuantity: Int = 1,

    @Column(name = "source_url", nullable = false, columnDefinition = "TEXT")
    var sourceUrl: String = "",
) : BaseEntity()

@Entity
@Table(
    name = "purchase_draft_pool_source",
    uniqueConstraints = [UniqueConstraint(columnNames = ["source_type", "source_code", "sku_code"])],
)
class PurchaseDraftPoolSource(
    @Column(name = "source_type", nullable = false, length = 32)
    var sourceType: String = "SALES_ORDER",

    @Column(name = "source_code", nullable = false, length = 128)
    var sourceCode: String = "",

    @Column(name = "sku_code", nullable = false, length = 128)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var status: PurchaseDraftSourceStatus = PurchaseDraftSourceStatus.ACTIVE,
) : BaseEntity()
