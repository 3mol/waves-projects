package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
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
 * 采购附加费用单（V3）：归集运费、清关关税、货运保险、包装杂费等采购附加费用，
 * 过账时按分摊方法把本位币金额摊到采购单行或收货单行，并按需驱动存货成本与往来结算。
 */
@Entity
@Table(
    name = "purchase_cost_charge",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_purchase_cost_charge_code", columnNames = ["charge_code"]),
    ],
    indexes = [
        Index(name = "idx_pcc_po_code", columnList = "purchase_order_code"),
        Index(name = "idx_pcc_ro_code", columnList = "receive_order_code"),
    ],
)
class PurchaseCostCharge : BaseEntity() {

    // 乐观锁：db profile 下并发过账/红冲同一费用单时后提交者撞版本冲突（9001 可重试）
    @Version
    @Column(nullable = false)
    var version: Long = 0

    @Column(name = "charge_code", nullable = false, length = 64)
    var chargeCode: String = ""

    @Column(name = "purchase_order_code", nullable = false, length = 64)
    var purchaseOrderCode: String = ""

    /** 为空表示收货前归集、摊到采购单行；非空表示收货后补录、只摊到该已确认收货单。 */
    @Column(name = "receive_order_code", length = 64)
    var receiveOrderCode: String? = null

    /** 费用项类型编码（`COST_ITEM_TYPE` 字典，如 FREIGHT / CUSTOMS_DUTY / INSURANCE / OTHER）。 */
    @Column(name = "cost_item_type", nullable = false, length = 32)
    var costItemType: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "allocation_method", nullable = false, length = 32)
    var allocationMethod: CostAllocationMethod = CostAllocationMethod.BY_AMOUNT

    /** true 计入存货到仓成本；false 只进往来费用结算、不进存货均价。 */
    @Column(nullable = false)
    var capitalizable: Boolean = true

    /** 费用原币币种代码（大写）。 */
    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = DEFAULT_CURRENCY_CODE

    /** 费用原币到本位币的锁定汇率，6 位小数。 */
    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = IDENTITY_EXCHANGE_RATE

    /** 费用金额（原币）：正向费用单为正，红字费用单为负。 */
    @Column(nullable = false, precision = 19, scale = 4)
    var amount: BigDecimal = BigDecimal.ZERO

    /** 费用金额（本位币），分摊的基数：正向为正，红字为负。 */
    @Column(name = "amount_base", nullable = false, precision = 19, scale = 4)
    var amountBase: BigDecimal = BigDecimal.ZERO

    /** 往来方类型（供应商或物流商），决定应付结算明细的归属。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "counterparty_type", nullable = false, length = 32)
    var counterpartyType: CounterpartyType = CounterpartyType.SUPPLIER

    @Column(name = "counterparty_code", nullable = false, length = 64)
    var counterpartyCode: String = ""

    /** 是否生成往来结算明细（应付）。 */
    @Column(nullable = false)
    var generateSettlement: Boolean = true

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    var status: PurchaseCostChargeStatus = PurchaseCostChargeStatus.DRAFT

    /**
     * 红冲关联编码：红字费用单上指向被其冲销的原费用单；
     * 原费用单被红冲后指向对应的红字费用单（`${原编码}-REV`）。未发生红冲时为空。
     */
    @Column(name = "reversed_charge_code", length = 64)
    var reversedChargeCode: String? = null

    /** 费用事由（红字费用单上为红冲原因）。 */
    @Column(length = 255)
    var reason: String? = null

    @Column(name = "operator_id", length = 64)
    var operatorId: String? = null

    @Column(name = "posted_at")
    var postedAt: LocalDateTime? = null

    /** 分摊落账明细（过账时按当时单据行重算并落库；红字单沿用原单分摊并取负）。 */
    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "charge_id", nullable = false)
    var allocations: MutableList<PurchaseCostChargeAllocation> = mutableListOf()
}

/** 附加费用在单个 SKU 上的分摊落账明细（随费用单级联持久化，无独立仓储）。 */
@Entity
@Table(name = "purchase_cost_charge_allocation")
class PurchaseCostChargeAllocation(
    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = "",

    /** 分摊权重基数：按金额为行未税货款、按数量为行数量、按权重为自定义权重。 */
    @Column(name = "weight_basis", nullable = false, precision = 19, scale = 4)
    var weightBasis: BigDecimal = BigDecimal.ZERO,

    /** 分摊到本 SKU 的本位币金额；各行之和严格等于费用单 `amountBase`。 */
    @Column(name = "allocated_amount_base", nullable = false, precision = 19, scale = 4)
    var allocatedAmountBase: BigDecimal = BigDecimal.ZERO,
) : BaseEntity()
