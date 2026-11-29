package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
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
    name = "purchase_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["purchase_order_code"])],
)
class PurchaseOrder : BaseEntity() {

    // 乐观锁（#81）：db profile 下并发 confirm/状态推进时后提交者撞版本冲突 → 9001 可重试，
    // 多实例部署的最终防线（in-memory 由 confirmLock 进程内锁承接）
    @Version
    @Column(nullable = false)
    var version: Long = 0


    @Column(name = "purchase_order_code", nullable = false)
    var purchaseOrderCode: String = ""

    @Column(name = "supplier_code", nullable = false)
    var supplierCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: PurchaseOrderStatus = PurchaseOrderStatus.DRAFT

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    var totalAmount: BigDecimal = BigDecimal.ZERO

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    var items: MutableList<PurchaseOrderItem> = mutableListOf()
}

@Entity
@Table(name = "purchase_order_item")
class PurchaseOrderItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,

    @Column(name = "unit_price", nullable = false, precision = 19, scale = 4)
    var unitPrice: BigDecimal = BigDecimal.ZERO,
) : BaseEntity() {

    @Column(name = "received_quantity", nullable = false)
    var receivedQuantity: Int = 0
}
