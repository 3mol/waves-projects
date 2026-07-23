package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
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
    name = "purchase_return",
    uniqueConstraints = [UniqueConstraint(columnNames = ["return_code"])],
)
class PurchaseReturn : BaseEntity() {

    @Column(name = "return_code", nullable = false)
    var returnCode: String = ""

    @Column(name = "supplier_code", nullable = false)
    var supplierCode: String = ""

    @Column(name = "purchase_order_code")
    var purchaseOrderCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PurchaseReturnStatus = PurchaseReturnStatus.DRAFT

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "purchase_return_id", nullable = false)
    var items: MutableList<ReturnItem> = mutableListOf()
}

@Entity
@Table(name = "purchase_return_item")
class ReturnItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO,
) : BaseEntity()
