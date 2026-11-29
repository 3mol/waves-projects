package cc.miaooo.waves.purchase.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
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

@Entity
@Table(
    name = "receive_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["receive_order_code"])],
)
class ReceiveOrder : BaseEntity() {

    // 乐观锁（#81）：db profile 下并发 confirm/状态推进时后提交者撞版本冲突 → 9001 可重试，
    // 多实例部署的最终防线（in-memory 由 confirmLock 进程内锁承接）
    @Version
    @Column(nullable = false)
    var version: Long = 0


    @Column(name = "receive_order_code", nullable = false)
    var receiveOrderCode: String = ""

    @Column(name = "supplier_code", nullable = false)
    var supplierCode: String = ""

    @Column(name = "warehouse_code", nullable = false)
    var warehouseCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ReceiveOrderStatus = ReceiveOrderStatus.DRAFT

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "receive_order_id", nullable = false)
    var items: MutableList<ReceiveOrderItem> = mutableListOf()
}

@Entity
@Table(name = "receive_order_item")
class ReceiveOrderItem(
    @Column(name = "purchase_order_code", nullable = false)
    var purchaseOrderCode: String = "",

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity()
