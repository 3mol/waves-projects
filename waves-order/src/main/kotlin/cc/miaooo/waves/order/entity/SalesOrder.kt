package cc.miaooo.waves.order.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesOrderAbnormalReason
import cc.miaooo.waves.common.enum.SalesOrderStatus
import cc.miaooo.waves.common.enum.SalesPlatform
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
    name = "sales_order",
    indexes = [
        Index(name = "idx_sales_order_code", columnList = "sales_order_code", unique = true),
        Index(name = "idx_sales_order_platform_order_no", columnList = "platform_order_no"),
        Index(name = "idx_sales_order_shop_code", columnList = "shop_code"),
    ],
)
class SalesOrder : BaseEntity() {

    @Column(name = "sales_order_code", nullable = false, length = 64, unique = true)
    var salesOrderCode: String = ""

    @Column(name = "platform_order_no", nullable = false, length = 128)
    var platformOrderNo: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: SalesOrderStatus = SalesOrderStatus.PENDING

    @Enumerated(EnumType.STRING)
    @Column(name = "abnormal_reason", length = 64)
    var abnormalReason: SalesOrderAbnormalReason? = null

    @Column(name = "abnormal_detail", columnDefinition = "TEXT")
    var abnormalDetail: String? = null

    @Column(name = "total_amount", nullable = false, precision = 18, scale = 4)
    var totalAmount: BigDecimal = BigDecimal.ZERO

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "sales_order_id", nullable = false)
    @OrderBy("id ASC")
    var items: MutableList<SalesOrderItem> = mutableListOf()
}

@Entity
@Table(
    name = "sales_order_item",
    indexes = [
        Index(name = "idx_sales_order_item_sku", columnList = "platform_sku"),
        Index(name = "idx_sales_order_item_product_sku", columnList = "product_sku"),
    ],
)
class SalesOrderItem(
    @Column(name = "platform_sku", nullable = false, length = 64)
    var platformSku: String = "",

    @Column(name = "product_sku", nullable = false, length = 64)
    var productSku: String = "",

    @Column(name = "quantity", nullable = false)
    var quantity: Int = 0,

    @Column(name = "unit_price", nullable = false, precision = 18, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO,
) : BaseEntity()
