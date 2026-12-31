package cc.miaooo.waves.logistics.entity

import cc.miaooo.waves.common.entity.BaseEntity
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
    name = "shipment",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["shipment_code"]),
        UniqueConstraint(columnNames = ["package_code"]),
    ],
)
class Shipment : BaseEntity() {

    @Column(name = "shipment_code", nullable = false)
    var shipmentCode: String = ""

    @Column(name = "package_code", nullable = false)
    var packageCode: String = ""

    @Column(name = "channel_code", nullable = false)
    var channelCode: String = ""

    @Column(name = "tracking_no", nullable = false)
    var trackingNo: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ShipmentStatus = ShipmentStatus.CREATED

    @Column(precision = 19, scale = 4)
    var freight: BigDecimal? = null

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "destination_country", nullable = false)
    var destinationCountry: String = ""

    @Column(name = "destination_zone", nullable = false)
    var destinationZone: String = ""

    @Column(precision = 19, scale = 4)
    var weight: BigDecimal? = null

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "shipment_logistics_attribute",
        joinColumns = [JoinColumn(name = "shipment_id")],
    )
    @Column(name = "attribute_code")
    @OrderBy
    var logisticsAttributes: MutableList<String> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "shipment_id", nullable = false)
    @OrderBy("eventTime")
    var events: MutableList<ShipmentEvent> = mutableListOf()
}

@Entity
@Table(name = "shipment_event")
class ShipmentEvent(
    @Column(name = "shipment_code", nullable = false)
    var shipmentCode: String = "",

    @Column(name = "event_time", nullable = false)
    var eventTime: LocalDateTime = LocalDateTime.now(),

    var location: String = "",

    @Column(nullable = false)
    var description: String = "",

    @Column(name = "status_code")
    var statusCode: String? = null,
) : BaseEntity()
