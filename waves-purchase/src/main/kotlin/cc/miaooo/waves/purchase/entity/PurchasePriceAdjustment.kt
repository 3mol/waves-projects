package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 采购事后价差调账单（V3）：收货入库后因供应商降价折让、发票价差更正等发起的红冲 / 蓝减 / 蓝补，
 * 过账时经 Outbox 扇出存货成本调整（PurchaseCostAdjusted）与结算调账（SettlementAdjustmentRequested）。
 */
@Entity
@Table(
    name = "purchase_price_adjustment",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_purchase_price_adj_code", columnNames = ["adjustment_code"]),
    ],
    indexes = [
        Index(name = "idx_ppa_po_code", columnList = "purchase_order_code"),
        Index(name = "idx_ppa_ro_code", columnList = "receive_order_code"),
    ],
)
class PurchasePriceAdjustment : BaseEntity() {

    // 乐观锁：db profile 下并发过账/取消同一调账单时后提交者撞版本冲突（9001 可重试）
    @Version
    @Column(nullable = false)
    var version: Long = 0

    @Column(name = "adjustment_code", nullable = false, length = 64)
    var adjustmentCode: String = ""

    /** 关联采购单编码，取自调账明细在收货单上所属的采购单。 */
    @Column(name = "purchase_order_code", nullable = false, length = 64)
    var purchaseOrderCode: String = ""

    /** 关联的已确认收货单编码。 */
    @Column(name = "receive_order_code", nullable = false, length = 64)
    var receiveOrderCode: String = ""

    /** 仓库编码，取自关联收货单。 */
    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "adjustment_type", nullable = false, length = 32)
    var adjustmentType: CostAdjustmentType = CostAdjustmentType.BLUE_DEDUCTION

    /** 存货价格快照修改模式，默认当期即时重算。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "snapshot_mode", nullable = false, length = 32)
    var snapshotMode: CostAdjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT

    /** 是否同步调整供应商应付。 */
    @Column(nullable = false)
    var adjustSettlement: Boolean = true

    /** 原币币种代码，继承自关联收货单的成本快照。 */
    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = DEFAULT_CURRENCY_CODE

    /** 锁定汇率，继承自关联收货单的成本快照。 */
    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = IDENTITY_EXCHANGE_RATE

    /** 原币含税调账额合计：红冲 / 蓝减为负、蓝补为正。 */
    @Column(name = "total_delta_amount", nullable = false, precision = 19, scale = 4)
    var totalDeltaAmount: BigDecimal = BigDecimal.ZERO

    /** 本位币未税存货成本调账额合计：红冲 / 蓝减为负、蓝补为正。 */
    @Column(name = "total_delta_cost_base", nullable = false, precision = 19, scale = 4)
    var totalDeltaCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "reason_code", nullable = false, length = 64)
    var reasonCode: String = ""

    @Column(name = "reason_detail", nullable = false, length = 500)
    var reasonDetail: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var status: PurchasePriceAdjustmentStatus = PurchasePriceAdjustmentStatus.DRAFT

    @Column(name = "operator_id", length = 64)
    var operatorId: String? = null

    @Column(name = "posted_at")
    var postedAt: LocalDateTime? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "adjustment_id", nullable = false)
    var items: MutableList<PurchasePriceAdjustmentItem> = mutableListOf()
}

/** 调账单明细行（按 SKU，随调账单级联持久化，无独立仓储）。 */
@Entity
@Table(name = "purchase_price_adjustment_item")
class PurchasePriceAdjustmentItem(
    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = "",

    /** 关联收货单上该 SKU 的收货数量。 */
    @Column(name = "original_qty", nullable = false)
    var originalQty: Int = 0,

    /** 数量调整：红冲为负（绝对值不超过 [originalQty]），蓝减 / 蓝补为 0。 */
    @Column(name = "adjust_qty", nullable = false)
    var adjustQty: Int = 0,

    /** 单价调整额（原币），仅录入留痕，不参与成本计算。 */
    @Column(name = "delta_unit_price", precision = 19, scale = 4)
    var deltaUnitPrice: BigDecimal? = null,

    /** 原币含税调账额：红冲 / 蓝减为负、蓝补为正。 */
    @Column(name = "delta_amount", nullable = false, precision = 19, scale = 4)
    var deltaAmount: BigDecimal = BigDecimal.ZERO,

    /** 本位币未税存货成本调账额：红冲 / 蓝减为负、蓝补为正。 */
    @Column(name = "delta_cost_base", nullable = false, precision = 19, scale = 4)
    var deltaCostBase: BigDecimal = BigDecimal.ZERO,
) : BaseEntity()
