package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal

@Entity
@Table(
    name = "inbound_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["inbound_order_code"])],
)
class InboundOrder : BaseEntity() {

    @Column(name = "inbound_order_code", nullable = false)
    var inboundOrderCode: String = ""

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false)
    var sourceType: InboundSourceType = InboundSourceType.MANUAL

    @Column(name = "source_code", nullable = false)
    var sourceCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: InboundOrderStatus = InboundOrderStatus.PROCESSING

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "inbound_order_id", nullable = false)
    var items: MutableList<InboundOrderItem> = mutableListOf()
}

@Entity
@Table(name = "inbound_order_item")
class InboundOrderItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity() {

    @Column(name = "unit_cost_base", precision = 19, scale = 6)
    var unitCostBase: BigDecimal? = null

    @Column(name = "total_cost_base", precision = 19, scale = 4)
    var totalCostBase: BigDecimal? = null

    @Column(name = "currency_code", length = 16)
    var currencyCode: String? = null

    @Column(name = "exchange_rate", precision = 19, scale = 6)
    var exchangeRate: BigDecimal? = null
}
