package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.entity.AggregateRoot
import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.entity.ValueObject
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.event.TransferFulfillmentCancelled
import cc.miaooo.waves.common.event.TransferFulfillmentCancelledPayload
import cc.miaooo.waves.common.event.TransferFulfillmentCancelCause
import cc.miaooo.waves.common.event.TransferFulfillmentCreated
import cc.miaooo.waves.common.event.TransferFulfillmentCreatedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDelivered
import cc.miaooo.waves.common.event.TransferFulfillmentDeliveredPayload
import cc.miaooo.waves.common.event.TransferFulfillmentDispatched
import cc.miaooo.waves.common.event.TransferFulfillmentDispatchedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentMemberAdded
import cc.miaooo.waves.common.event.TransferFulfillmentMemberAddedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentOrderSnapshot
import cc.miaooo.waves.common.event.TransferFulfillmentPacked
import cc.miaooo.waves.common.event.TransferFulfillmentPackedPayload
import cc.miaooo.waves.common.event.TransferFulfillmentTransported
import cc.miaooo.waves.common.event.TransferFulfillmentTransportedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.exception.BusinessException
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
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 调拨履约聚合根（docs/transfer-ddd/03-fulfillment-aggregate.md，#44）：
 * 多张已确认调拨单（同目的仓）合并生成的仓库执行载体：下发 → 装箱 → 交运 → 签收。
 * Box 自调拨单聚合迁入为本聚合子实体；箱内容是 SKU 级物理事实，不携带单据归属
 * （归属 = 交运时的归集分配决策，DispatchAllocationPolicy）。
 */
@Entity
@Table(
    name = "transfer_fulfillment",
    uniqueConstraints = [UniqueConstraint(columnNames = ["fulfillment_code"])],
)
class TransferFulfillment private constructor() : AggregateRoot() {

    @Column(name = "fulfillment_code", nullable = false)
    var fulfillmentCode: String = ""
        private set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TransferFulfillmentStatus = TransferFulfillmentStatus.PENDING
        private set

    /** 目的仓（创建时定——合并前置的根，后续并入成员同守卫） */
    @Column(name = "to_warehouse_code", nullable = false)
    var toWarehouseCode: String = ""
        private set

    /** 首批交运时一次性定值，此后不可变 */
    @Column(name = "channel_code")
    var channelCode: String? = null
        private set

    /** 成员单编码快照：交运前可追加、不可摘除；实时挂接以调拨单侧为准（对账口径 §10） */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "fulfillment_member_order",
        joinColumns = [JoinColumn(name = "transfer_fulfillment_id")],
        uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_fulfillment_id", "transfer_order_code"])],
    )
    @Column(name = "transfer_order_code", nullable = false)
    var memberOrderCodes: MutableList<String> = mutableListOf()
        private set

    @Column
    var remark: String? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_fulfillment_id", nullable = false)
    var boxes: MutableList<Box> = mutableListOf()
        private set

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_fulfillment_id", nullable = false)
    var inboundLinks: MutableList<InboundOrderLink> = mutableListOf()
        private set

    /** 交运归集分配结果（append-only，审计与签收事件的 items 来源） */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "fulfillment_dispatch_allocation",
        joinColumns = [JoinColumn(name = "transfer_fulfillment_id")],
    )
    var allocations: MutableList<AllocationLine> = mutableListOf()
        private set

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0

    // ———— 创建与下发 ————

    /** 并入成员（交运前可持续并仓）；WAIT_TRANSPORT 并入即回退重装 */
    fun addMemberOrder(snapshot: OrderSnapshot, operator: Operator) {
        if (status == TransferFulfillmentStatus.DISPATCHING ||
            status == TransferFulfillmentStatus.IN_TRANSIT ||
            status == TransferFulfillmentStatus.COMPLETED ||
            status == TransferFulfillmentStatus.CANCELLED
        ) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许并入成员")
        }
        if (snapshot.toWarehouseCode != toWarehouseCode) {
            throw BusinessException(
                BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION,
                "成员单目的仓不一致: ${snapshot.transferOrderCode} → ${snapshot.toWarehouseCode}，本履约 → $toWarehouseCode"
            )
        }
        if (snapshot.transferOrderCode in memberOrderCodes) return // 幂等：重复并入/事件重投安全
        memberOrderCodes += snapshot.transferOrderCode
        val wasPacked = status == TransferFulfillmentStatus.WAIT_TRANSPORT
        if (wasPacked) status = TransferFulfillmentStatus.WAREHOUSE_PROCESSING // 新成员无箱，回退重装
        registerEvent(
            TransferFulfillmentMemberAdded(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentMemberAddedPayload(
                    fulfillmentCode = fulfillmentCode,
                    transferOrderCode = snapshot.transferOrderCode,
                    warehouseProcessing = status == TransferFulfillmentStatus.WAREHOUSE_PROCESSING && !wasPacked,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    /** 下发仓库（PENDING→WAREHOUSE_PROCESSING，幂等）：出库单已在调拨单 confirm 时创建并锁定 */
    fun dispatchToWarehouse(operator: Operator) {
        if (status == TransferFulfillmentStatus.WAREHOUSE_PROCESSING) return
        if (status != TransferFulfillmentStatus.PENDING) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许下发")
        }
        status = TransferFulfillmentStatus.WAREHOUSE_PROCESSING
        registerEvent(
            TransferFulfillmentDispatched(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentDispatchedPayload(
                    fulfillmentCode = fulfillmentCode,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    // ———— 装箱 ————

    /** 装箱（SKU 级物理事实；池级守恒对照成员快照 5034；packForOrderCode 仅提示） */
    fun addBox(boxCode: String, items: List<SkuQty>, packForOrderCode: String?, memberSnapshots: List<OrderSnapshot>, operator: Operator) {
        if (status != TransferFulfillmentStatus.WAREHOUSE_PROCESSING) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许装箱")
        }
        if (items.isEmpty() || items.any { it.quantity < 1 }) {
            throw fulfillmentStatusInvalid("箱内明细不能为空且数量必须 ≥ 1")
        }
        if (packForOrderCode != null && packForOrderCode !in memberOrderCodes) {
            throw BusinessException(
                BusinessException.BOX_ORDER_NOT_IN_FULFILLMENT,
                "装箱指定的调拨单不是本履约成员: $packForOrderCode"
            )
        }
        // ④ 箱内 SKU ∈ 成员单明细并集（5035）
        val memberSkus = memberSnapshots.flatMap { s -> s.items.map { it.skuCode } }.toSet()
        items.forEach { sq ->
            if (sq.skuCode !in memberSkus) {
                throw BusinessException(
                    BusinessException.BOX_SKU_NOT_IN_MEMBER_ORDERS,
                    "箱内 SKU 不在成员调拨单明细内: ${sq.skuCode}"
                )
            }
        }
        // ⑤ 池级装箱守恒：Σ已装 + 本箱 ≤ Σ_成员单(planned − cancelled)（5034）
        val pooled = pooledRemainingBySku(memberSnapshots)
        val packed = packedBySku()
        items.groupBy { it.skuCode }.forEach { (sku, lines) ->
            val delta = lines.sumOf { it.quantity }
            val allowed = pooled[sku] ?: 0
            if (packed.getOrDefault(sku, 0) + delta > allowed) {
                throw BusinessException(
                    BusinessException.BOX_QTY_EXCEED,
                    "装箱超过池级可装量: SKU=$sku, 已装=${packed[sku] ?: 0}, 本箱=$delta, 池余量=$allowed"
                )
            }
        }
        boxes += Box().apply {
            this.boxCode = boxCode
            this.packForOrderCode = packForOrderCode
            this.items = items.map { BoxItem(it.skuCode, it.quantity) }.toMutableList()
        }
    }

    /** 删箱（未交运；repack 后修正箱族的入口） */
    fun removeBox(boxCode: String) {
        if (status !in setOf(TransferFulfillmentStatus.WAREHOUSE_PROCESSING, TransferFulfillmentStatus.WAIT_TRANSPORT)) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许删箱")
        }
        val box = findBox(boxCode)
        if (box.status != BoxStatus.CREATED) {
            throw BusinessException(BusinessException.TRANSFER_STATUS_INVALID, "仅CREATED箱可删除: $boxCode")
        }
        boxes.remove(box)
    }

    /** 称重/量方（CREATED 期间可修正，交运随箱定型） */
    fun measureBox(boxCode: String, measurements: BoxMeasurements) {
        val box = findBox(boxCode)
        if (box.status != BoxStatus.CREATED) {
            throw BusinessException(BusinessException.TRANSFER_STATUS_INVALID, "已交运箱的度量已定型: $boxCode")
        }
        box.measurements = measurements
    }

    /** 装箱完成（WAREHOUSE_PROCESSING→WAIT_TRANSPORT；须有箱） */
    fun completePacking(operator: Operator) {
        if (status != TransferFulfillmentStatus.WAREHOUSE_PROCESSING) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许装箱完成")
        }
        if (boxes.isEmpty()) {
            throw fulfillmentStatusInvalid("无箱不可装箱完成")
        }
        status = TransferFulfillmentStatus.WAIT_TRANSPORT
        registerEvent(
            TransferFulfillmentPacked(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentPackedPayload(
                    fulfillmentCode = fulfillmentCode,
                    boxes = boxes.map { box ->
                        cc.miaooo.waves.common.event.TransferFulfillmentBoxSnapshot(
                            boxCode = box.boxCode,
                            transferOrderCode = box.packForOrderCode,
                            items = box.items.map { TransferItemSnapshot(it.skuCode, it.quantity) },
                        )
                    },
                ),
            )
        )
    }

    /** 重新装箱（WAIT_TRANSPORT→WAREHOUSE_PROCESSING；须全部箱未交运） */
    fun repack() {
        if (status != TransferFulfillmentStatus.WAIT_TRANSPORT) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许重装")
        }
        if (boxes.any { it.status != BoxStatus.CREATED }) {
            throw fulfillmentStatusInvalid("存在已交运箱，不可重装")
        }
        status = TransferFulfillmentStatus.WAREHOUSE_PROCESSING
    }

    // ———— 交运 ————

    /**
     * 交运前置校验 + 计划（不落状态）：箱 CREATED、渠道一致、归集分配可行（5034）。
     * 分配结果由应用层在 completeDispatch 落账（本方法纯校验，可安全重试）。
     */
    fun planDispatch(boxCodes: List<String>, channelCode: String, memberSnapshots: List<OrderSnapshot>): List<AllocationLine> {
        if (status !in setOf(TransferFulfillmentStatus.WAIT_TRANSPORT, TransferFulfillmentStatus.DISPATCHING)) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许交运")
        }
        val dispatchBoxes = boxCodes.map { findBox(it) }
        dispatchBoxes.forEach { box ->
            if (box.status != BoxStatus.CREATED) {
                throw BusinessException(BusinessException.TRANSFER_STATUS_INVALID, "仅CREATED箱可交运: ${box.boxCode}")
            }
        }
        if (this.channelCode == null) {
            this.channelCode = channelCode // 首批定值（未落库前仅暂存，completeDispatch 落账）
        } else if (this.channelCode != channelCode) {
            throw BusinessException(BusinessException.TRANSFER_STATUS_INVALID, "交运渠道与首批不一致: ${this.channelCode}")
        }
        // 归集分配（提示优先 + FIFO）：每 (单, SKU) Σ已分配 + 本批 ≤ planned − cancelled（5034）
        val allocation = DispatchAllocationPolicy.allocate(dispatchBoxes, memberSnapshots, allocations)
        return allocation
    }

    /** 交运落账：箱 DISPATCHED + 入库单关联 + 分配留档 + 状态推进 + Transported 事件 */
    fun completeDispatch(
        shipmentCode: String,
        inboundOrderCode: String,
        boxCodes: List<String>,
        channelCode: String,
        allocation: List<AllocationLine>,
        operator: Operator,
    ) {
        val dispatchBoxes = boxCodes.map { findBox(it) }
        this.channelCode = channelCode
        dispatchBoxes.forEach { box ->
            box.status = BoxStatus.DISPATCHED
            box.shipmentCode = shipmentCode
            box.inboundOrderCode = inboundOrderCode
            box.dispatchedAt = LocalDateTime.now()
        }
        inboundLinks += InboundOrderLink().apply {
            this.shipmentCode = shipmentCode
            this.inboundOrderCode = inboundOrderCode
        }
        allocations += allocation.map { line ->
            AllocationLine(
                shipmentCode = shipmentCode,
                transferOrderCode = line.transferOrderCode,
                skuCode = line.skuCode,
                quantity = line.quantity,
            )
        }
        val allDispatched = boxes.isNotEmpty() && boxes.all { it.status != BoxStatus.CREATED }
        status = if (allDispatched) TransferFulfillmentStatus.IN_TRANSIT else TransferFulfillmentStatus.DISPATCHING
        registerEvent(
            TransferFulfillmentTransported(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentTransportedPayload(
                    fulfillmentCode = fulfillmentCode,
                    shipmentCode = shipmentCode,
                    orders = allocation.groupBy({ it.transferOrderCode }) { TransferItemSnapshot(it.skuCode, it.quantity) }
                        .map { (order, items) ->
                            TransferFulfillmentOrderSnapshot(
                                transferOrderCode = order,
                                items = items,
                                allDispatched = allDispatched,
                            )
                        },
                ),
            )
        )
    }

    // ———— 签收（ShipmentCompleted 消费链） ————

    /**
     * 箱签收：DISPATCHED → DELIVERED（幂等跳过）；同批入库单全部箱 DELIVERED 后 link.confirmed；
     * 全部箱 DELIVERED → COMPLETED + Delivered 事件（items 沿用交运分配）。
     */
    fun applyBoxesDelivered(shipmentCode: String, boxCodes: List<String>): Boolean {
        var changed = false
        boxCodes.forEach { code ->
            val box = findBox(code)
            if (box.status == BoxStatus.DISPATCHED) {
                box.status = BoxStatus.DELIVERED
                box.deliveredAt = LocalDateTime.now()
                changed = true
            }
        }
        if (!changed) return false
        inboundLinks.filter { it.shipmentCode == shipmentCode }.forEach { link ->
            link.confirmed = boxes.filter { it.inboundOrderCode == link.inboundOrderCode }
                .all { it.status == BoxStatus.DELIVERED }
        }
        val allDelivered = boxes.isNotEmpty() && boxes.all { it.status == BoxStatus.DELIVERED }
        if (allDelivered) {
            status = TransferFulfillmentStatus.COMPLETED
        }
        registerEvent(
            TransferFulfillmentDelivered(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentDeliveredPayload(
                    fulfillmentCode = fulfillmentCode,
                    shipmentCode = shipmentCode,
                    orders = allocations.filter { it.shipmentCode == shipmentCode }
                        .groupBy({ it.transferOrderCode }) { TransferItemSnapshot(it.skuCode, it.quantity) }
                        .map { (order, items) ->
                            TransferFulfillmentOrderSnapshot(
                                transferOrderCode = order,
                                items = items,
                                allDelivered = allDelivered,
                            )
                        },
                ),
            )
        )
        return true
    }

    // ———— 取消 ————

    /** 取消（MANUAL/级联）：仅交运前（全部箱 CREATED，INV-F5） */
    fun cancel(cause: TransferFulfillmentCancelCause, operator: Operator) {
        if (status !in setOf(
                TransferFulfillmentStatus.PENDING,
                TransferFulfillmentStatus.WAREHOUSE_PROCESSING,
                TransferFulfillmentStatus.WAIT_TRANSPORT,
            )
        ) {
            throw fulfillmentStatusInvalid("当前状态 $status 不允许取消（有箱在途即不可取消）")
        }
        if (boxes.any { it.status != BoxStatus.CREATED }) {
            throw fulfillmentStatusInvalid("存在已交运箱，不可取消")
        }
        status = TransferFulfillmentStatus.CANCELLED
        registerEvent(
            TransferFulfillmentCancelled(
                aggregateId = fulfillmentCode,
                payload = TransferFulfillmentCancelledPayload(
                    fulfillmentCode = fulfillmentCode,
                    cause = cause,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    /**
     * 成员单取消评估（消费 TransferOrderCancelled）：已 CANCELLED 幂等跳过；
     * 实时成员全部终态且本履约无箱 → 级联取消；否则状态不变（池失衡由交运分配守卫硬拦截 + 告警）。
     */
    fun evaluateCancellation(activeMemberCodes: List<String>): Boolean {
        if (status == TransferFulfillmentStatus.CANCELLED) return false
        if (status in setOf(TransferFulfillmentStatus.PENDING, TransferFulfillmentStatus.WAREHOUSE_PROCESSING, TransferFulfillmentStatus.WAIT_TRANSPORT) &&
            activeMemberCodes.isEmpty() && boxes.all { it.status == BoxStatus.CREATED }
        ) {
            cancel(TransferFulfillmentCancelCause.MEMBER_CANCELLED, Operator())
            return true
        }
        return false
    }

    fun editRemark(remark: String?) {
        if (status == TransferFulfillmentStatus.COMPLETED || status == TransferFulfillmentStatus.CANCELLED) {
            throw fulfillmentStatusInvalid("终态履约单不可编辑备注")
        }
        this.remark = remark
    }

    // ———— 内部 ————

    fun findBox(boxCode: String): Box = boxes.find { it.boxCode == boxCode }
        ?: throw BusinessException(BusinessException.BOX_NOT_FOUND, "箱子不存在: $boxCode")

    private fun packedBySku(): Map<String, Int> =
        boxes.filter { it.status == BoxStatus.CREATED }
            .flatMap { it.items }
            .groupBy({ it.skuCode }) { it.quantity }
            .mapValues { (_, v) -> v.sum() }

    private fun pooledRemainingBySku(memberSnapshots: List<OrderSnapshot>): Map<String, Int> =
        memberSnapshots.flatMap { s -> s.items.map { it.skuCode to it.remainingQty } }
            .groupBy({ it.first }) { it.second }
            .mapValues { (_, v) -> v.sum() }

    private fun fulfillmentStatusInvalid(message: String) =
        BusinessException(BusinessException.TRANSFER_FULFILLMENT_STATUS_INVALID, message)

    companion object {
        /**
         * 创建（PENDING）：聚合内守卫同目的仓（5032）；「全部 CONFIRMED/未挂接他单」
         * 由应用层读单后校验（FulfillmentMergePolicy），快照入参（C1-3 ②）。
         * 事件 TransferFulfillmentCreated——消费器逐单调拨单 joinFulfillment（C1-4：
         * 绝不在此事务回填调拨单）。
         */
        fun createFrom(snapshots: List<OrderSnapshot>, fulfillmentCode: String, remark: String?, operator: Operator): TransferFulfillment {
            if (snapshots.isEmpty()) throw BusinessException(
                BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION, "成员调拨单不能为空"
            )
            if (snapshots.map { it.transferOrderCode }.distinct().size != snapshots.size) {
                throw BusinessException(
                    BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION, "成员调拨单编码重复"
                )
            }
            val warehouses = snapshots.map { it.toWarehouseCode }.distinct()
            if (warehouses.size != 1) {
                throw BusinessException(
                    BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION,
                    "成员调拨单目的仓不一致: ${warehouses.joinToString(", ")}"
                )
            }
            return TransferFulfillment().apply {
                this.fulfillmentCode = fulfillmentCode
                this.toWarehouseCode = warehouses.single()
                this.remark = remark
                this.memberOrderCodes = snapshots.map { it.transferOrderCode }.toMutableList()
                registerEvent(
                    TransferFulfillmentCreated(
                        aggregateId = fulfillmentCode,
                        payload = TransferFulfillmentCreatedPayload(
                            fulfillmentCode = fulfillmentCode,
                            memberOrderCodes = snapshots.map { it.transferOrderCode },
                            toWarehouseCode = toWarehouseCode,
                            operatorId = operator.userId,
                            operatorName = operator.userName,
                        ),
                    )
                )
            }
        }
    }
}

/**
 * 箱（履约聚合子实体，#44 自调拨单聚合迁入）：
 * 箱内容为 SKU 级物理事实，不建模单据归属；packForOrderCode 为按单装箱提示（非权威）。
 */
@Entity
@Table(
    name = "box",
    uniqueConstraints = [UniqueConstraint(columnNames = ["box_code"])],
)
class Box : BaseEntity() {

    @Column(name = "box_code", nullable = false)
    var boxCode: String = ""

    /** 按单装箱提示（可空）：交运分配策略优先遵循 */
    @Column(name = "pack_for_order_code")
    var packForOrderCode: String? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "box_id", nullable = false)
    var items: MutableList<BoxItem> = mutableListOf()

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: BoxStatus = BoxStatus.CREATED

    @Column(name = "shipment_code")
    var shipmentCode: String? = null

    /** 箱-入库单关联（交运回填一次，同批多箱共用一张 IB-MPS- 单） */
    @Column(name = "inbound_order_code")
    var inboundOrderCode: String? = null

    @jakarta.persistence.Embedded
    var measurements: BoxMeasurements? = null

    @Column(name = "dispatched_at")
    var dispatchedAt: LocalDateTime? = null

    @Column(name = "delivered_at")
    var deliveredAt: LocalDateTime? = null
}

@jakarta.persistence.Embeddable
class BoxMeasurements(
    var weight: BigDecimal? = null,
    var length: BigDecimal? = null,
    var width: BigDecimal? = null,
    var height: BigDecimal? = null,
) : ValueObject

/** 箱内行：装箱快照（SKU 级物理事实，定型永不修改） */
@Entity
@Table(name = "box_item")
class BoxItem(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : BaseEntity()

/** 入库单关联（目的仓在途链接；confirmed 状态唯一归属，一单多箱共用） */
@Entity
@Table(
    name = "inbound_order_link",
    uniqueConstraints = [UniqueConstraint(columnNames = ["inbound_order_code"])],
)
class InboundOrderLink : BaseEntity() {

    @Column(name = "shipment_code", nullable = false)
    var shipmentCode: String = ""

    @Column(name = "inbound_order_code", nullable = false)
    var inboundOrderCode: String = ""

    @Column(nullable = false)
    var confirmed: Boolean = false
}

/** 交运归集分配行（append-only 留档：事件载荷与调拨单数量流水的来源） */
@jakarta.persistence.Embeddable
class AllocationLine(
    @Column(name = "shipment_code", nullable = false)
    var shipmentCode: String = "",

    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = "",

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : ValueObject

/** 成员单快照（命令入参，不持久化，C1-3 ②） */
data class OrderSnapshot(
    val transferOrderCode: String,
    val toWarehouseCode: String,
    val items: List<ItemSnapshot>,
) {
    data class ItemSnapshot(val skuCode: String, val plannedQty: Int, val cancelledQty: Int) {
        val remainingQty: Int get() = plannedQty - cancelledQty
    }

    fun remainingQtyOf(skuCode: String): Int = items.filter { it.skuCode == skuCode }.sumOf { it.remainingQty }
}

/**
 * 交运归集分配策略（主文档 §7，纯函数）：
 * 箱级 packForOrderCode 提示优先（该单余量足够时），其余按成员单确认次序 FIFO；
 * 守卫每 (单, SKU) Σ已分配(历史) + 本批 ≤ planned − cancelled（5034）。
 */
object DispatchAllocationPolicy {

    fun allocate(
        boxes: List<Box>,
        memberSnapshots: List<OrderSnapshot>,
        historicalAllocations: List<AllocationLine>,
    ): List<AllocationLine> {
        val result = mutableListOf<AllocationLine>()
        // (order, sku) -> 已分配（历史批次）
        val allocated = historicalAllocations
            .groupBy({ it.transferOrderCode to it.skuCode }) { it.quantity }
            .mapValues { (_, v) -> v.sum() }
            .toMutableMap()

        fun remainingOf(order: String, sku: String): Int {
            val snapshot = memberSnapshots.find { it.transferOrderCode == order }
                ?: return 0
            return snapshot.remainingQtyOf(sku) - (allocated[order to sku] ?: 0)
        }

        boxes.forEach { box ->
            box.items.groupBy { it.skuCode }.forEach { (sku, boxItems) ->
                var toAllocate = boxItems.sumOf { it.quantity }
                // 提示优先：packForOrderCode 余量足够时整批给该单
                val hintOrder = box.packForOrderCode
                if (hintOrder != null) {
                    val hintRemaining = remainingOf(hintOrder, sku)
                    val take = minOf(toAllocate, hintRemaining)
                    if (take > 0) {
                        result += AllocationLine(transferOrderCode = hintOrder, skuCode = sku, quantity = take)
                        allocated[hintOrder to sku] = (allocated[hintOrder to sku] ?: 0) + take
                        toAllocate -= take
                    }
                }
                // 其余按成员单确认次序 FIFO
                for (snapshot in memberSnapshots) {
                    if (toAllocate == 0) break
                    val order = snapshot.transferOrderCode
                    val take = minOf(toAllocate, remainingOf(order, sku))
                    if (take > 0) {
                        result += AllocationLine(transferOrderCode = order, skuCode = sku, quantity = take)
                        allocated[order to sku] = (allocated[order to sku] ?: 0) + take
                        toAllocate -= take
                    }
                }
                if (toAllocate > 0) {
                    throw BusinessException(
                        BusinessException.BOX_QTY_EXCEED,
                        "交运分配不可行: SKU=$sku 剩余 $toAllocate 无法归集到成员单余量（成员取消收缩池或物理超装，请 repack 摘量后重试）"
                    )
                }
            }
        }
        return result
    }
}
