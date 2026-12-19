package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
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
    name = "outbound_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["outbound_order_code"])],
)
class OutboundOrder : BaseEntity() {

    // 乐观锁（#81）：db profile 下并发确认同单时后提交者撞版本冲突 → 9001 可重试，
    // 多实例部署的最终防线（in-memory 由 AggregateLockRegistry 进程内锁承接）
    @Version
    @Column(nullable = false)
    var version: Long = 0

    @Column(name = "outbound_order_code", nullable = false)
    var outboundOrderCode: String = ""

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false)
    var sourceType: OutboundSourceType = OutboundSourceType.MANUAL

    @Column(name = "source_code", nullable = false)
    var sourceCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: OutboundOrderStatus = OutboundOrderStatus.PROCESSING

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "outbound_order_id", nullable = false)
    var items: MutableList<OutboundOrderItem> = mutableListOf()
}

@Entity
@Table(name = "outbound_order_item")
class OutboundOrderItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity() {

    @Column(name = "confirmed_quantity", nullable = false)
    var confirmedQuantity: Int = 0

    @Column(name = "unit_cost_base", precision = 19, scale = 6)
    var unitCostBase: BigDecimal? = null

    @Column(name = "total_cost_base", precision = 19, scale = 4)
    var totalCostBase: BigDecimal? = null

    @Column(name = "currency_code", length = 16)
    var currencyCode: String? = null

    @Column(name = "exchange_rate", precision = 19, scale = 6)
    var exchangeRate: BigDecimal? = null
}
