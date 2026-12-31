package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDateTime

enum class TransferTransitCostStatus {
    IN_TRANSIT,
    CAPITALIZED,
}

/**
 * 调拨在途成本表（源仓交运挂账 → 目的仓签收 + 头程运费资本化核销）。
 */
@Entity
@Table(
    name = "transfer_in_transit_cost",
    uniqueConstraints = [UniqueConstraint(columnNames = ["shipment_code", "sku_code"])],
)
class TransferInTransitCost : BaseEntity() {

    @Column(name = "shipment_code", nullable = false, length = 128)
    var shipmentCode: String = ""

    @Column(name = "transfer_order_code", nullable = false, length = 128)
    var transferOrderCode: String = ""

    @Column(name = "from_warehouse_code", nullable = false, length = 64)
    var fromWarehouseCode: String = ""

    @Column(name = "to_warehouse_code", nullable = false, length = 64)
    var toWarehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "quantity", nullable = false)
    var quantity: Int = 0

    @Column(name = "goods_cost_base", nullable = false, precision = 19, scale = 4)
    var goodsCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "allocated_freight_base", nullable = false, precision = 19, scale = 4)
    var allocatedFreightBase: BigDecimal = BigDecimal.ZERO

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: TransferTransitCostStatus = TransferTransitCostStatus.IN_TRANSIT

    @Column(name = "outbound_order_code", length = 128)
    var outboundOrderCode: String? = null

    @Column(name = "inbound_order_code", length = 128)
    var inboundOrderCode: String? = null

    @Column(name = "capitalized_at")
    var capitalizedAt: LocalDateTime? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0
}
