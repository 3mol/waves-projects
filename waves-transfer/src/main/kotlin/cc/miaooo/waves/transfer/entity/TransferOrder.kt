package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.entity.AggregateRoot
import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.ProcessLabel
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.event.TransferOrderCancelled
import cc.miaooo.waves.common.event.TransferOrderCancelledPayload
import cc.miaooo.waves.common.event.TransferOrderConfirmed
import cc.miaooo.waves.common.event.TransferOrderConfirmedPayload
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
import java.time.LocalDateTime

/**
 * 调拨单聚合根（docs/transfer-ddd/02-transfer-order-aggregate.md，#43 目标态）。
 * 状态迁移唯一入口 = 聚合行为方法（D1：status private set）；
 * 行级数量与根级额度均为 append-only 流水，当前值是流水投影（INV-T9，无可变数量列）。
 */
@Entity
@Table(
    name = "transfer_order",
    uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_order_code"])],
)
class TransferOrder private constructor() : AggregateRoot() {

    @Column(name = "transfer_order_code", nullable = false)
    var transferOrderCode: String = ""
        private set

    /** 计划编码：confirm 时必填（#43 起无灰度开关，为空直接拒绝） */
    @Column(name = "transfer_plan_code")
    var transferPlanCode: String? = null
        private set

    @Column(name = "from_warehouse_code", nullable = false)
    var fromWarehouseCode: String = ""
        private set

    @Column(name = "to_warehouse_code", nullable = false)
    var toWarehouseCode: String = ""
        private set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TransferStatus = TransferStatus.DRAFT
        private set

    /** 履约挂接（N-1，一单一履约 INV-T5；#44 履约事件驱动写入） */
    @Column(name = "fulfillment_code")
    var fulfillmentCode: String? = null
        private set

    @Column(name = "outbound_order_code")
    var outboundOrderCode: String? = null
        private set

    @Column
    var remark: String? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_order_id", nullable = false)
    var items: MutableList<TransferItem> = mutableListOf()
        private set

    /** 既有 Box（#44 迁入履约聚合；#43 期间旧装箱/交运路径仍持有） */
    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_order_id", nullable = false)
    var boxes: MutableList<Box> = mutableListOf()

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "transfer_order_quota_flow",
        joinColumns = [JoinColumn(name = "transfer_order_id")],
        uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_order_id", "sku_code", "kind", "source_ref"])],
    )
    var quotaFlows: MutableList<QuotaFlow> = mutableListOf()
        private set

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_order_id", nullable = false)
    var cancelDetails: MutableList<TransferCancelDetail> = mutableListOf()
        private set

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "transfer_order_label", joinColumns = [JoinColumn(name = "transfer_order_id")])
    @Enumerated(EnumType.STRING)
    @Column(name = "label", nullable = false)
    var labels: MutableSet<ProcessLabel> = mutableSetOf()
        private set

    @Column(name = "confirmed_at")
    var confirmedAt: LocalDateTime? = null
        private set

    @Column(name = "completed_at")
    var completedAt: LocalDateTime? = null
        private set

    @Column(name = "cancelled_at")
    var cancelledAt: LocalDateTime? = null
        private set

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0

    // ———— 数量投影（读侧） ————

    fun balanceOf(skuCode: String): QuantityBalance =
        QuantityBalance.of(items.find { it.skuCode == skuCode }?.flows ?: emptyList())

    fun totalDispatched(): Int = items.sumOf { balanceOf(it.skuCode).qtyOf(QuantityFlowKind.DISPATCHED) }

    // ———— 生命周期 ————

    fun replaceItems(planCode: String?, newItems: List<SkuQty>) {
        guardDraft("修改明细")
        validateItems(newItems)
        transferPlanCode = planCode
        items = newItems.map { TransferItem(transferOrderCode, it.skuCode) }.toMutableList()
        items.forEach { item ->
            item.flows += QuantityFlow(
                kind = QuantityFlowKind.PLANNED,
                qty = newItems.first { it.skuCode == item.skuCode }.quantity,
                sourceRef = "PLAN",
            )
        }
    }

    /**
     * 确认（DRAFT→CONFIRMED）：PLANNED 数量流水已在创建/整行替换时落账；
     * 前置额度校验由应用层在 planCode 锁内经 PlanQuotaGuard 完成，
     * 聚合据通过结果追加根级 OCCUPY 额度流水；事件 TransferOrderConfirmed。
     */
    fun confirm(operator: Operator) {
        guardDraft("确认")
        val planCode = transferPlanCode
            ?: throw BusinessException(
                BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT,
                "调拨单未关联计划，confirm 必须命中计划（transferPlanCode 为空直接拒绝）"
            )
        if (items.any { it.plannedQty < 1 }) {
            throw statusInvalid("调拨明细缺少计划量，不可确认")
        }
        appendQuotaFlows(
            QuotaFlowKind.OCCUPY,
            items.associate { it.skuCode to it.plannedQty },
            "CONFIRM", operator,
        )
        status = TransferStatus.CONFIRMED
        confirmedAt = LocalDateTime.now()
        registerEvent(
            TransferOrderConfirmed(
                aggregateId = transferOrderCode,
                payload = TransferOrderConfirmedPayload(
                    transferOrderCode = transferOrderCode,
                    transferPlanCode = planCode,
                    toWarehouseCode = toWarehouseCode,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    /** 回填出库单编码：confirm 链路一次；其后不可变（重建出库单仅 cancelItems 链路走 replaceOutbound） */
    fun recordOutbound(outboundOrderCode: String) {
        if (this.outboundOrderCode != null) {
            throw statusInvalid("出库单编码已回填，不可重复回填")
        }
        this.outboundOrderCode = outboundOrderCode
    }

    /** cancelItems 的出库单重建（02 文档 §5 ACL 方案 A）：仅允许替换未交运确认的出库单编码 */
    fun replaceOutbound(newOutboundOrderCode: String) {
        if (totalDispatched() > 0) {
            throw statusInvalid("已有交运量，不可重建出库单")
        }
        outboundOrderCode = newOutboundOrderCode
    }

    // ———— 取消（两形态） ————

    /** 整单取消：守卫 dispatched 全为 0（INV-G8 交运不可逆）；追加 FULL 留痕与 CANCELLED/RELEASE 流水 */
    fun cancel(reason: String, operator: Operator) {
        if (status !in CANCELABLE) throw statusInvalid("当前状态 $status 不允许整单取消")
        if (totalDispatched() > 0) {
            throw statusInvalid("已有交运量，整单取消被拒绝（交运不可逆，可部分取消余量）")
        }
        val remaining = items.associate { it.skuCode to balanceOf(it.skuCode).remainingQty }
            .filterValues { it > 0 }
        remaining.forEach { (sku, qty) ->
            itemOf(sku).flows += QuantityFlow(
                kind = QuantityFlowKind.CANCELLED, qty = qty, sourceRef = cancelRef(),
                operatorId = operator.userId, operatorName = operator.userName,
            )
        }
        // RELEASE 仅针对已占用额度（DRAFT 未占用则无额度流水）
        appendQuotaFlows(QuotaFlowKind.RELEASE, occupiedNetBySku(), cancelRef(), operator)
        appendCancelDetail(TransferCancelType.FULL, remaining.map { SkuQty(it.key, it.value) }, reason, operator)
        status = TransferStatus.CANCELLED
        cancelledAt = LocalDateTime.now()
        registerEvent(
            TransferOrderCancelled(
                aggregateId = transferOrderCode,
                payload = TransferOrderCancelledPayload(
                    transferOrderCode = transferOrderCode,
                    fulfillmentCode = fulfillmentCode,
                    reason = reason,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    /**
     * 部分取消：守恒越界拒绝（5036）；打标 PARTIAL_CANCELLED；
     * 全部行余量归零时的终态二分（INV-T8）：dispatched==0 → 整单 CANCELLED + 取消事件；否则状态不变。
     */
    fun cancelItems(requested: List<SkuQty>, reason: String, operator: Operator) {
        if (status !in PARTIAL_CANCELABLE) throw statusInvalid("当前状态 $status 不允许部分取消")
        val merged = requested.groupBy { it.skuCode }.mapValues { (_, v) -> v.sumOf { it.quantity } }
        val appended = mutableMapOf<String, Int>()
        merged.forEach { (sku, qty) ->
            val item = itemOf(sku)
            val flow = QuantityFlow(
                kind = QuantityFlowKind.CANCELLED, qty = qty, sourceRef = cancelRef(),
                operatorId = operator.userId, operatorName = operator.userName,
            )
            QuantityBalance.of(item.flows).checkAppend(flow) // 5036
            item.flows += flow
            appended[sku] = qty
        }
        appendQuotaFlows(QuotaFlowKind.REDUCE, appended, cancelRef(), operator)
        appendCancelDetail(TransferCancelType.PARTIAL, appended.map { SkuQty(it.key, it.value) }, reason, operator)
        labels += ProcessLabel.PARTIAL_CANCELLED
        // INV-T8 终态二分
        val allRemainingZero = items.all { balanceOf(it.skuCode).remainingQty == 0 }
        if (allRemainingZero && totalDispatched() == 0) {
            status = TransferStatus.CANCELLED
            cancelledAt = LocalDateTime.now()
            registerEvent(
                TransferOrderCancelled(
                    aggregateId = transferOrderCode,
                    payload = TransferOrderCancelledPayload(
                        transferOrderCode = transferOrderCode,
                        fulfillmentCode = fulfillmentCode,
                        reason = reason,
                        operatorId = operator.userId,
                        operatorName = operator.userName,
                    ),
                )
            )
        }
    }

    // ———— 履约挂接（#44 事件驱动；本步先落命令） ————

    fun joinFulfillment(fulfillmentCode: String) {
        when {
            this.fulfillmentCode == fulfillmentCode -> return // 幂等
            this.fulfillmentCode != null -> throw BusinessException(
                BusinessException.ORDER_ALREADY_IN_FULFILLMENT,
                "调拨单已挂接履约单: ${this.fulfillmentCode}"
            )
            status != TransferStatus.CONFIRMED -> throw statusInvalid("当前状态 $status 不可挂接履约")
        }
        this.fulfillmentCode = fulfillmentCode
    }

    fun leaveFulfillment() {
        if (fulfillmentCode == null && status == TransferStatus.CONFIRMED) return // 良性重投
        if (fulfillmentCode == null ||
            status !in setOf(TransferStatus.CONFIRMED, TransferStatus.WAREHOUSE_PROCESSING, TransferStatus.WAIT_TRANSPORT)
        ) {
            throw statusInvalid("当前状态 $status 不可解挂履约")
        }
        fulfillmentCode = null
        status = TransferStatus.CONFIRMED
    }

    fun enterWarehouseProcessing() {
        if (status == TransferStatus.WAREHOUSE_PROCESSING) return
        if (status != TransferStatus.CONFIRMED || fulfillmentCode == null) {
            throw statusInvalid("当前状态 $status 未挂接履约，不可进入仓库作业")
        }
        status = TransferStatus.WAREHOUSE_PROCESSING
    }

    fun markPacked() {
        if (status == TransferStatus.WAIT_TRANSPORT) return
        if (status != TransferStatus.WAREHOUSE_PROCESSING || fulfillmentCode == null) {
            throw statusInvalid("当前状态 $status 不可标记装箱完成")
        }
        status = TransferStatus.WAIT_TRANSPORT
    }

    // ———— 数量回写（事件/旧交运路径驱动；幂等判重 = 流水 (kind, sourceRef) 唯一键） ————

    fun applyDispatched(shipmentCode: String, lines: List<SkuQty>, allDispatched: Boolean) {
        // ① 幂等判重：任一行 (sku, DISPATCHED, shipmentCode) 已存在则整单跳过
        if (lines.any { line -> itemOfOrNull(line.skuCode)?.flows?.any { it.kind == QuantityFlowKind.DISPATCHED && it.sourceRef == shipmentCode } == true }) {
            return
        }
        // ② 状态守卫（CONFIRMED 仅旧交运路径；#44 履约路径必经 WAIT_TRANSPORT 后移除）
        if (status !in setOf(
                TransferStatus.CONFIRMED, TransferStatus.WAIT_TRANSPORT,
                TransferStatus.DISPATCHING, TransferStatus.IN_TRANSIT,
            )
        ) {
            throw statusInvalid("当前状态 $status 不允许交运回写")
        }
        // ③ 守恒（5036）
        lines.forEach { line ->
            val item = itemOf(line.skuCode)
            val flow = QuantityFlow(
                kind = QuantityFlowKind.DISPATCHED, qty = line.quantity, sourceRef = shipmentCode,
            )
            QuantityBalance.of(item.flows).checkAppend(flow)
            item.flows += flow
        }
        status = if (allDispatched) TransferStatus.IN_TRANSIT else TransferStatus.DISPATCHING
    }

    fun applyDelivered(shipmentCode: String, lines: List<SkuQty>, allDelivered: Boolean): Boolean {
        // ① 幂等判重
        if (lines.any { line -> itemOfOrNull(line.skuCode)?.flows?.any { it.kind == QuantityFlowKind.DELIVERED && it.sourceRef == shipmentCode } == true }) {
            return false
        }
        // ② 状态守卫：COMPLETED 幂等跳过；其余非交运态（如 CANCELLED，INV-T8 保证不会有签收事件）跳过不上抛
        if (status == TransferStatus.COMPLETED) return false
        if (status !in setOf(TransferStatus.DISPATCHING, TransferStatus.IN_TRANSIT)) return false
        lines.forEach { line ->
            val item = itemOf(line.skuCode)
            val flow = QuantityFlow(
                kind = QuantityFlowKind.DELIVERED, qty = line.quantity, sourceRef = shipmentCode,
            )
            QuantityBalance.of(item.flows).checkAppend(flow)
            item.flows += flow
        }
        if (allDelivered) {
            status = TransferStatus.COMPLETED
            completedAt = LocalDateTime.now()
            registerEvent(
                TransferCompleted(
                    aggregateId = transferOrderCode,
                    payload = TransferCompletedPayload(
                        transferOrderCode = transferOrderCode,
                        fromWarehouseCode = fromWarehouseCode,
                        toWarehouseCode = toWarehouseCode,
                        items = items.map { TransferItemSnapshot(it.skuCode, it.plannedQty) },
                    ),
                )
            )
        }
        return true
    }

    fun editRemark(remark: String?) {
        if (status == TransferStatus.COMPLETED || status == TransferStatus.CANCELLED) {
            throw statusInvalid("终态调拨单不可编辑备注")
        }
        this.remark = remark
    }

    // ———— 内部 ————

    /** 当前每 SKU 净占用（OCCUPY − REDUCE − RELEASE 投影；DRAFT 为 0） */
    private fun occupiedNetBySku(): Map<String, Int> =
        quotaFlows.groupBy({ it.skuCode }) { flow ->
            when (flow.kind) {
                QuotaFlowKind.OCCUPY -> flow.qty
                QuotaFlowKind.REDUCE, QuotaFlowKind.RELEASE -> -flow.qty
            }
        }.mapValues { (_, v) -> v.sum() }.filterValues { it > 0 }

    private fun guardDraft(action: String) {
        if (status != TransferStatus.DRAFT) throw statusInvalid("当前状态 $status 不允许$action")
    }

    private fun statusInvalid(message: String) =
        BusinessException(BusinessException.TRANSFER_STATUS_INVALID, message)

    private fun itemOf(skuCode: String): TransferItem =
        items.find { it.skuCode == skuCode }
            ?: throw BusinessException(BusinessException.TRANSFER_STATUS_INVALID, "SKU 不在调拨明细内: $skuCode")

    private fun itemOfOrNull(skuCode: String): TransferItem? = items.find { it.skuCode == skuCode }

    private fun appendQuotaFlows(kind: QuotaFlowKind, quantities: Map<String, Int>, sourceRef: String, operator: Operator) {
        quantities.forEach { (sku, qty) ->
            if (qty > 0) {
                quotaFlows += QuotaFlow(
                    skuCode = sku, kind = kind, qty = qty, sourceRef = sourceRef,
                    operatorId = operator.userId, operatorName = operator.userName,
                )
            }
        }
    }

    private fun appendCancelDetail(type: TransferCancelType, items: List<SkuQty>, reason: String, operator: Operator) {
        cancelDetails += TransferCancelDetail(
            type = type, reason = reason,
            operatorId = operator.userId, operatorName = operator.userName,
        ).apply {
            this.items = items.map { SkuQtyEmbeddable(it) }.toMutableList()
        }
    }

    private fun cancelRef(): String = "CANCEL-${cancelDetails.size + 1}"

    companion object {
        private val CANCELABLE = setOf(
            TransferStatus.DRAFT, TransferStatus.CONFIRMED,
            TransferStatus.WAREHOUSE_PROCESSING, TransferStatus.WAIT_TRANSPORT,
        )
        private val PARTIAL_CANCELABLE = setOf(
            TransferStatus.CONFIRMED, TransferStatus.WAREHOUSE_PROCESSING,
            TransferStatus.WAIT_TRANSPORT, TransferStatus.DISPATCHING,
        )

        /** 创建（DRAFT）：仓库存在性由应用层 Feign 校验（C1-3 ②） */
        fun create(
            transferOrderCode: String,
            transferPlanCode: String?,
            fromWarehouseCode: String,
            toWarehouseCode: String,
            items: List<SkuQty>,
            remark: String?,
        ): TransferOrder {
            if (fromWarehouseCode == toWarehouseCode) {
                throw BusinessException(
                    BusinessException.TRANSFER_SAME_WAREHOUSE,
                    "源仓库与目标仓库不能相同: $fromWarehouseCode"
                )
            }
            validateItems(items)
            return TransferOrder().apply {
                this.transferOrderCode = transferOrderCode
                this.transferPlanCode = transferPlanCode
                this.fromWarehouseCode = fromWarehouseCode
                this.toWarehouseCode = toWarehouseCode
                this.remark = remark
                this.items = items.map { TransferItem(transferOrderCode, it.skuCode) }.toMutableList()
                // 计划量即 PLANNED 流水（数量事实以流水承载，INV-T9；无并列可变列）
                this.items.forEach { item ->
                    item.flows += QuantityFlow(
                        kind = QuantityFlowKind.PLANNED,
                        qty = items.first { it.skuCode == item.skuCode }.quantity,
                        sourceRef = "PLAN",
                    )
                }
            }
        }

        private fun validateItems(items: List<SkuQty>) {
            if (items.isEmpty()) throw statusInvalidStatic("调拨明细不能为空")
            if (items.any { it.quantity < 1 }) throw statusInvalidStatic("调拨数量必须 ≥ 1")
            if (items.groupBy { it.skuCode }.size != items.size) {
                throw statusInvalidStatic("同单 SKU 不可重复")
            }
        }

        private fun statusInvalidStatic(message: String) =
            BusinessException(BusinessException.TRANSFER_STATUS_INVALID, message)
    }
}

/**
 * 货物行（02 文档 §2）：行壳 + 数量流水宿主，无可变数量字段；
 * plannedQty 即确认时的计划量（PLANNED 流水投影，确认前为 0）。
 */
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
) : cc.miaooo.waves.common.entity.BaseEntity() {

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "transfer_item_quantity_flow",
        joinColumns = [JoinColumn(name = "transfer_item_id")],
        uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_item_id", "kind", "source_ref"])],
    )
    var flows: MutableList<QuantityFlow> = mutableListOf()

    val plannedQty: Int
        get() = QuantityBalance.of(flows).qtyOf(QuantityFlowKind.PLANNED)
}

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
