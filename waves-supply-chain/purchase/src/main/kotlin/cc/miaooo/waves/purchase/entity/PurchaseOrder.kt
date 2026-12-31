package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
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

@Entity
@Table(
    name = "purchase_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["purchase_order_code"])],
)
class PurchaseOrder : BaseEntity() {

    // 乐观锁（#81）：db profile 下并发 confirm/状态推进时后提交者撞版本冲突 → 9001 可重试，
    // 多实例部署的最终防线（in-memory 由 confirmLock 进程内锁承接）
    @Version
    @Column(nullable = false)
    var version: Long = 0


    @Column(name = "purchase_order_code", nullable = false)
    var purchaseOrderCode: String = ""

    @Column(name = "supplier_code", nullable = false)
    var supplierCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PurchaseOrderStatus = PurchaseOrderStatus.DRAFT

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    var totalAmount: BigDecimal = BigDecimal.ZERO

    // —— 阶段 3 第 3 站多币种与成本构成（V3）：建单/编辑时锁定，确认后不再随基础数据汇率变化 ——

    /** 原币币种代码（大写），历史数据与默认值为 CNY。 */
    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = DEFAULT_CURRENCY_CODE

    /** 锁定汇率：1 单位原币兑换多少本位币，6 位小数。 */
    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = IDENTITY_EXCHANGE_RATE

    /** 录入单价口径：true 为含税单价，false 为未税单价（兼容老数据）。 */
    @Column(name = "tax_included", nullable = false)
    var taxIncluded: Boolean = false

    /** 税率（如 0.1300 表示 13%）。 */
    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 4)
    var taxRate: BigDecimal = BigDecimal.ZERO

    /** 未税货款总额（原币）：存货成本的计税口径。 */
    @Column(name = "goods_amount_excl_tax", nullable = false, precision = 19, scale = 4)
    var goodsAmountExclTax: BigDecimal = BigDecimal.ZERO

    /** 税额合计（原币）。 */
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 4)
    var taxAmount: BigDecimal = BigDecimal.ZERO

    /** 已过账可资本化附加费汇总（本位币）：含挂本采购单与挂其收货单补录的费用单，红冲时对称减扣。 */
    @Column(name = "extra_cost_total_base", nullable = false, precision = 19, scale = 4)
    var extraCostTotalBase: BigDecimal = BigDecimal.ZERO

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    var items: MutableList<PurchaseOrderItem> = mutableListOf()
}

@Entity
@Table(name = "purchase_order_item")
class PurchaseOrderItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO,
) : BaseEntity() {

    @Column(name = "received_quantity", nullable = false)
    var receivedQuantity: Int = 0

    // —— 阶段 3 第 3 站成本构成（V3）：由建单/编辑按含税口径换算，附加费过账/红冲时重算 ——

    /** 未税参考单价（原币）。 */
    @Column(name = "unit_price_excl_tax", nullable = false, precision = 19, scale = 4)
    var unitPriceExclTax: BigDecimal = BigDecimal.ZERO

    /** 单位税额（原币）。 */
    @Column(name = "unit_tax_amount", nullable = false, precision = 19, scale = 4)
    var unitTaxAmount: BigDecimal = BigDecimal.ZERO

    /** 已分摊到本行的可资本化附加费合计（本位币，整行数量口径）。 */
    @Column(name = "allocated_extra_cost_base", nullable = false, precision = 19, scale = 4)
    var allocatedExtraCostBase: BigDecimal = BigDecimal.ZERO

    /** 到仓单位成本（本位币未税）：`(本位币未税货款 + 已分摊附加费) / 数量`。 */
    @Column(name = "landed_unit_cost_base", nullable = false, precision = 19, scale = 6)
    var landedUnitCostBase: BigDecimal = BigDecimal.ZERO
}
