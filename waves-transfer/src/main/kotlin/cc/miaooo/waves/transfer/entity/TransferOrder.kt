package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.TransferStatus
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.LocalDateTime

@Entity
@Table(
    name = "transfer_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_order_code"])],
)
class TransferOrder : BaseEntity() {

    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = ""

    @Column(name = "from_warehouse_code", nullable = false)
    var fromWarehouseCode: String = ""

    @Column(name = "to_warehouse_code", nullable = false)
    var toWarehouseCode: String = ""

    /** 关联调拨计划编码（第 1 步 #42 仅预留；confirm 额度校验第 2 步 #43 接入） */
    @Column(name = "transfer_plan_code")
    var transferPlanCode: String? = null

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TransferStatus = TransferStatus.DRAFT

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_order_id", nullable = false)
    var items: MutableList<TransferItem> = mutableListOf()

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_order_id", nullable = false)
    var boxes: MutableList<Box> = mutableListOf()

    @Column(name = "outbound_order_code")
    var outboundOrderCode: String? = null

    @Column
    var remark: String? = null

    @Column(name = "confirmed_at")
    var confirmedAt: LocalDateTime? = null

    @Column(name = "completed_at")
    var completedAt: LocalDateTime? = null

    @Column(name = "cancelled_at")
    var cancelledAt: LocalDateTime? = null
}

@Entity
@Table(
    name = "transfer_item",
    uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_order_id", "sku_code"])],
)
class TransferItem(
    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = "",

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,

    @Column(name = "dispatched_quantity", nullable = false)
    var dispatchedQuantity: Int = 0,

    @Column(name = "delivered_quantity", nullable = false)
    var deliveredQuantity: Int = 0,
) : BaseEntity()

@Entity
@Table(
    name = "box",
    uniqueConstraints = [UniqueConstraint(columnNames = ["box_code"])],
)
class Box : BaseEntity() {

    @Column(name = "box_code", nullable = false)
    var boxCode: String = ""

    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = ""

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "box_id", nullable = false)
    var items: MutableList<BoxItem> = mutableListOf()

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: BoxStatus = BoxStatus.CREATED

    @Column(name = "shipment_code")
    var shipmentCode: String? = null

    @Column(name = "dispatched_at")
    var dispatchedAt: LocalDateTime? = null

    @Column(name = "delivered_at")
    var deliveredAt: LocalDateTime? = null
}

@Entity
@Table(name = "box_item")
class BoxItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity()
