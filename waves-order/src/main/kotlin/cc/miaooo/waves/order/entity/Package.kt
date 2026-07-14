package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PackageStatus
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import java.math.BigDecimal

@Entity
@Table(
    name = "package",
    indexes = [
        Index(name = "idx_package_code", columnList = "package_code", unique = true),
        Index(name = "idx_package_fulfillment_code", columnList = "fulfillment_order_code"),
        Index(name = "idx_package_shipment_code", columnList = "shipment_code"),
    ],
)
class Package : BaseEntity() {

    @Column(name = "package_code", nullable = false, length = 64, unique = true)
    var packageCode: String = ""

    @Column(name = "fulfillment_order_code", nullable = false, length = 64)
    var fulfillmentOrderCode: String = ""

    @Column(name = "weight", precision = 18, scale = 4)
    var weight: BigDecimal? = null

    @Column(name = "shipment_code", length = 64)
    var shipmentCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: PackageStatus = PackageStatus.CREATED

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "package_id", nullable = false)
    @OrderBy("id ASC")
    var items: MutableList<PackageItem> = mutableListOf()
}

@Entity
@Table(
    name = "package_item",
    indexes = [
        Index(name = "idx_package_item_sku", columnList = "sku_code"),
    ],
)
class PackageItem(
    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = "",

    @Column(name = "quantity", nullable = false)
    var quantity: Int = 0,
) : BaseEntity()
