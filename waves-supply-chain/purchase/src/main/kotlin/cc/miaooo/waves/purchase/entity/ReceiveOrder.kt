package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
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
    name = "receive_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["receive_order_code"])],
)
class ReceiveOrder : BaseEntity() {

    // 乐观锁（#81）：db profile 下并发 confirm/状态推进时后提交者撞版本冲突 → 9001 可重试，
    // 多实例部署的最终防线（in-memory 由 confirmLock 进程内锁承接）
    @Version
    @Column(nullable = false)
    var version: Long = 0


    @Column(name = "receive_order_code", nullable = false)
    var receiveOrderCode: String = ""

    @Column(name = "supplier_code", nullable = false)
    var supplierCode: String = ""

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ReceiveOrderStatus = ReceiveOrderStatus.DRAFT

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "receive_order_id", nullable = false)
    var items: MutableList<ReceiveOrderItem> = mutableListOf()
}

@Entity
@Table(name = "receive_order_item")
class ReceiveOrderItem(
    @Column(name = "purchase_order_code", nullable = false)
    var purchaseOrderCode: String = "",

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity() {

    // —— 阶段 3 第 3 站到仓成本固化（V3）：确认收货时按采购单行当前成本写入，之后只随附加费过账/红冲调整 ——

    /** 单位货款成本（本位币未税）：`采购单行未税单价 × 汇率`。 */
    @Column(name = "unit_goods_cost_base", nullable = false, precision = 19, scale = 6)
    var unitGoodsCostBase: BigDecimal = BigDecimal.ZERO

    /** 单位附加费成本（本位币）：本行分摊到的可资本化附加费 / 本行数量。 */
    @Column(name = "unit_extra_cost_base", nullable = false, precision = 19, scale = 6)
    var unitExtraCostBase: BigDecimal = BigDecimal.ZERO

    /** 到仓单位成本（本位币）= 单位货款成本 + 单位附加费成本。 */
    @Column(name = "unit_landed_cost_base", nullable = false, precision = 19, scale = 6)
    var unitLandedCostBase: BigDecimal = BigDecimal.ZERO

    /** 本行到仓总成本（本位币）：透传库存入库单的成本口径，也是附加费补录/红冲的累计基数。 */
    @Column(name = "total_cost_base", nullable = false, precision = 19, scale = 4)
    var totalCostBase: BigDecimal = BigDecimal.ZERO

    /** 本行所属采购单的币种快照。 */
    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = DEFAULT_CURRENCY_CODE

    /** 本行所属采购单的锁定汇率快照。 */
    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = IDENTITY_EXCHANGE_RATE
}
