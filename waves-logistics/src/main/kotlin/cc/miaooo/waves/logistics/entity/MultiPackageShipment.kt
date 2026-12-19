package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.ShipmentStatus
import jakarta.persistence.CascadeType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

@Entity
@Table(
    name = "multi_package_shipment",
    uniqueConstraints = [UniqueConstraint(columnNames = ["shipment_code"])],
)
class MultiPackageShipment : BaseEntity() {

    @Column(name = "shipment_code", nullable = false)
    var shipmentCode: String = ""

    @Column(name = "channel_code", nullable = false)
    var channelCode: String = ""

    @Column(name = "tracking_no", nullable = false)
    var trackingNo: String = ""

    @Column(name = "destination_warehouse_code", nullable = false)
    var destinationWarehouseCode: String = ""

    @Column(name = "destination_country", nullable = false)
    var destinationCountry: String = ""

    @Column(name = "destination_zone", nullable = false)
    var destinationZone: String = ""

    @Column(precision = 19, scale = 4)
    var weight: BigDecimal? = null

    @Column(precision = 19, scale = 4)
    var freight: BigDecimal? = null

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "multi_package_shipment_logistics_attribute",
        joinColumns = [JoinColumn(name = "shipment_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var logisticsAttributes: MutableList<String> = mutableListOf()

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ShipmentStatus = ShipmentStatus.CREATED

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "shipment_id", nullable = false)
    @OrderBy
    var boxes: MutableList<MultiPackageShipmentBox> = mutableListOf()

    @Column(name = "dispatched_at")
    var dispatchedAt: LocalDateTime? = null

    @Column(name = "completed_at")
    var completedAt: LocalDateTime? = null
}

@Entity
@Table(
    name = "multi_package_shipment_box",
    uniqueConstraints = [UniqueConstraint(columnNames = ["box_code"])],
)
class MultiPackageShipmentBox(
    @Column(name = "box_code", nullable = false)
    var boxCode: String = "",

    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = "",

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: BoxStatus = BoxStatus.CREATED,

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "box_id", nullable = false)
    @OrderBy
    var items: MutableList<MultiPackageShipmentBoxItem> = mutableListOf(),

    @Column(name = "dispatched_at")
    var dispatchedAt: LocalDateTime? = null,

    @Column(name = "delivered_at")
    var deliveredAt: LocalDateTime? = null,
) : BaseEntity()

@Entity
@Table(name = "multi_package_shipment_box_item")
class MultiPackageShipmentBoxItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity()
