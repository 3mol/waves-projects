package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.FulfillmentStatus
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
import jakarta.persistence.Transient

@Entity
@Table(
    name = "fulfillment_order",
    indexes = [
        Index(name = "idx_fulfillment_order_code", columnList = "fulfillment_order_code", unique = true),
        Index(name = "idx_fulfillment_order_sales_order_code", columnList = "sales_order_code"),
        Index(name = "idx_fulfillment_order_outbound", columnList = "outbound_order_code"),
    ],
)
class FulfillmentOrder : BaseEntity() {

    @Column(name = "fulfillment_order_code", nullable = false, length = 64, unique = true)
    var fulfillmentOrderCode: String = ""

    @Column(name = "sales_order_code", nullable = false, length = 64)
    var salesOrderCode: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 32)
    var warehouseCode: String = ""

    @Column(name = "outbound_order_code", length = 64)
    var outboundOrderCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: FulfillmentStatus = FulfillmentStatus.PENDING

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "fulfillment_order_id", nullable = false)
    @OrderBy("id ASC")
    var items: MutableList<FulfillmentItem> = mutableListOf()

    /**
     * 未被使用——DTO 通过 PackageService 查询。保留以维持原实体形状，标 @Transient 让 JPA 忽略。
     */
    @Transient
    var packages: MutableList<Package> = mutableListOf()
}

@Entity
@Table(
    name = "fulfillment_item",
    indexes = [
        Index(name = "idx_fulfillment_item_sku", columnList = "sku_code"),
    ],
)
class FulfillmentItem(
    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = "",

    @Column(name = "quantity", nullable = false)
    var quantity: Int = 0,
) : BaseEntity()
