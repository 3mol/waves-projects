package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.entity.AggregateRoot
import cc.miaooo.waves.common.entity.ValueObject
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.event.TransferPlanCancelled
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

/**
 * 调拨计划聚合根（docs/transfer-ddd/01-plan-aggregate.md）。
 * 额度的唯一事实来源：导入分货批次形成额度，约束调拨单确认时的额度占用。
 * 状态迁移唯一入口 = 聚合行为方法（D1：status 为 private set）。
 */
@Entity
@Table(
    name = "transfer_plan",
    uniqueConstraints = [UniqueConstraint(columnNames = ["transfer_plan_code"])],
)
class TransferPlan private constructor() : AggregateRoot() {

    @Column(name = "transfer_plan_code", nullable = false)
    var transferPlanCode: String = ""
        private set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: TransferPlanStatus = TransferPlanStatus.DRAFT
        private set

    @Column
    var remark: String? = null

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "transfer_plan_id", nullable = false)
    var batches: MutableList<QuotaBatch> = mutableListOf()
        private set

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0

    /** 编辑备注：终态计划不可编辑（5024） */
    fun editRemark(remark: String?) {
        guardNotTerminal("编辑备注")
        this.remark = remark
    }

    /**
     * 导入一个分货批次（C2 样板：一次导入 = 一个聚合内原子动作）。
     * 守卫：① status ∈ {DRAFT, SUBMITTED}（PERFORMING 起禁导入——扩容走新计划）
     *      ② importTaskCode 未被使用过（聚合内查重；仓储 existsByImportTaskCode 全局兜底由应用层先做）
     *      ③ 行内 quantity ≥ 1、skuCode/toWarehouseCode 非空；同键多行合并求和
     */
    fun importQuotaBatch(importTaskCode: String, lines: List<QuotaLineInput>, @Suppress("UNUSED_PARAMETER") operator: Operator) {
        if (status !in setOf(TransferPlanStatus.DRAFT, TransferPlanStatus.SUBMITTED)) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许导入额度批次")
        }
        if (lines.isEmpty()) {
            throw BusinessExceptionFactory.planStatusInvalid("额度批次至少包含一行")
        }
        if (batches.any { it.importTaskCode == importTaskCode }) {
            throw BusinessExceptionFactory.importDuplicate(importTaskCode)
        }
        val merged = lines.groupBy { it.toWarehouseCode to it.skuCode }
            .mapValues { (_, v) -> v.sumOf { it.quantity } }
        merged.forEach { (key, qty) ->
            if (qty < 1) throw BusinessExceptionFactory.planStatusInvalid("额度行数量必须 ≥ 1: $key")
        }
        val seq = batches.maxOfOrNull { it.batchSequence } ?: 0
        batches += QuotaBatch(
            batchCode = "${transferPlanCode}-B${seq + 1}",
            batchSequence = seq + 1,
            importTaskCode = importTaskCode,
            lines = merged.map { (key, qty) ->
                QuotaLine(toWarehouseCode = key.first, skuCode = key.second, quantity = qty)
            }.toMutableList(),
        )
    }

    /**
     * 删除批次（整批，级联删行）。守恒守卫：删除后每个键 Σ活跃占用 ≤ Σ其余批次行量。
     * 活跃占用由应用层经 sumActiveOccupationByPlan 现算传入（跨聚合读白名单，C1-3 ①）。
     */
    fun removeQuotaBatch(batchCode: String, activeOccupation: Map<WarehouseSkuKey, Int>, @Suppress("UNUSED_PARAMETER") operator: Operator) {
        val batch = batches.find { it.batchCode == batchCode }
            ?: throw BusinessExceptionFactory.batchNotFound(batchCode)
        val remaining = batches.filter { it !== batch }
            .flatMap { it.lines }
            .groupBy { WarehouseSkuKey(it.toWarehouseCode, it.skuCode) }
            .mapValues { (_, v) -> v.sumOf { l -> l.quantity } }
        val conflicts = activeOccupation.filter { (key, occupied) ->
            (remaining[key] ?: 0) < occupied
        }
        if (conflicts.isNotEmpty()) {
            throw BusinessExceptionFactory.hasActiveOccupation(
                "批次 $batchCode 删除后额度不足，冲突键: ${conflicts.keys.sortedBy { it.toString() }}"
            )
        }
        batches.remove(batch)
    }

    /** 提交（DRAFT→SUBMITTED）：须已有至少一个额度批次（INV-P1） */
    fun submit(@Suppress("UNUSED_PARAMETER") operator: Operator) {
        if (status != TransferPlanStatus.DRAFT) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许提交")
        }
        if (batches.isEmpty()) {
            throw BusinessExceptionFactory.planStatusInvalid("计划无额度批次，不可提交")
        }
        status = TransferPlanStatus.SUBMITTED
    }

    /** 开始执行（SUBMITTED→PERFORMING）：TransferOrderConfirmed 事件消费触发；幂等跳过（at-least-once 安全） */
    fun startPerforming() {
        if (status == TransferPlanStatus.PERFORMING) return
        if (status != TransferPlanStatus.SUBMITTED) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许开始执行")
        }
        status = TransferPlanStatus.PERFORMING
    }

    /** 完结（SUBMITTED|PERFORMING→FINISHED，人工） */
    fun finish(@Suppress("UNUSED_PARAMETER") operator: Operator) {
        if (status !in setOf(TransferPlanStatus.SUBMITTED, TransferPlanStatus.PERFORMING)) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许完结")
        }
        status = TransferPlanStatus.FINISHED
    }

    /** 取消（DRAFT|SUBMITTED→CANCELLED）：须无任何活跃占用（INV-P3，事前杜绝悬挂占用） */
    fun cancel(operator: Operator, activeOccupation: Map<WarehouseSkuKey, Int>) {
        if (status !in setOf(TransferPlanStatus.DRAFT, TransferPlanStatus.SUBMITTED)) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许取消")
        }
        if (activeOccupation.values.any { it > 0 }) {
            throw BusinessExceptionFactory.hasActiveOccupation("计划存在活跃额度占用，请先取消旗下调拨单")
        }
        status = TransferPlanStatus.CANCELLED
        registerEvent(
            TransferPlanCancelled(
                aggregateId = transferPlanCode,
                payload = cc.miaooo.waves.common.event.TransferPlanCancelledPayload(
                    transferPlanCode = transferPlanCode,
                    operatorId = operator.userId,
                    operatorName = operator.userName,
                ),
            )
        )
    }

    private fun guardNotTerminal(action: String) {
        if (status == TransferPlanStatus.FINISHED || status == TransferPlanStatus.CANCELLED) {
            throw BusinessExceptionFactory.planStatusInvalid("当前状态 $status 不允许$action")
        }
    }

    companion object {
        /** 创建（DRAFT）；编码查重（5023）由应用层经仓储执行 */
        fun create(transferPlanCode: String, remark: String?): TransferPlan {
            if (transferPlanCode.isBlank()) {
                throw BusinessExceptionFactory.codeDuplicate("调拨计划编码不能为空")
            }
            return TransferPlan().apply {
                this.transferPlanCode = transferPlanCode
                this.remark = remark
                this.status = TransferPlanStatus.DRAFT
            }
        }
    }
}

/** 分货批次：一次导入动作的快照，导入一次成型、后续只读（不可变实体，INV-P5） */
@Entity
@Table(
    name = "quota_batch",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["batch_code"]),
        UniqueConstraint(columnNames = ["import_task_code"]),
    ],
)
class QuotaBatch private constructor() : cc.miaooo.waves.common.entity.BaseEntity() {

    @Column(name = "batch_code", nullable = false)
    var batchCode: String = ""

    /** 同计划内批次序号（batchCode = "{planCode}-B{seq}" 的序号部分，删除后不复用） */
    @Column(name = "batch_sequence", nullable = false)
    var batchSequence: Int = 0

    /** 导入幂等键（全局唯一，INV-P4） */
    @Column(name = "import_task_code", nullable = false)
    var importTaskCode: String = ""

    @OneToMany(cascade = [CascadeType.ALL], orphanRemoval = true)
    @JoinColumn(name = "quota_batch_id", nullable = false)
    var lines: MutableList<QuotaLine> = mutableListOf()

    constructor(batchCode: String, batchSequence: Int, importTaskCode: String, lines: MutableList<QuotaLine>) : this() {
        this.batchCode = batchCode
        this.batchSequence = batchSequence
        this.importTaskCode = importTaskCode
        this.lines = lines
    }
}

/** 额度行：(toWarehouseCode, skuCode, quantity) 值对象，持久化为 quota_batch_line 子表 */
@Entity
@Table(name = "quota_batch_line")
class QuotaLine(
    @Column(name = "to_warehouse_code", nullable = false)
    var toWarehouseCode: String = "",

    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(nullable = false)
    var quantity: Int = 0,
) : cc.miaooo.waves.common.entity.BaseEntity(), ValueObject

/** 额度键：(目的仓, SKU) */
data class WarehouseSkuKey(val warehouseCode: String, val skuCode: String)

/** 导入命令行入参 */
data class QuotaLineInput(val toWarehouseCode: String, val skuCode: String, val quantity: Int)

/** 审计操作者值对象（01 文档 §5；鉴权接入前以默认值落形） */
data class Operator(val userId: String = "system", val userName: String = "系统")

/** 领域内错误工厂：收敛调拨计划段的 BusinessException 构造 */
private object BusinessExceptionFactory {
    fun planStatusInvalid(message: String) =
        cc.miaooo.waves.common.exception.BusinessException(
            cc.miaooo.waves.common.exception.BusinessException.TRANSFER_PLAN_STATUS_INVALID, message
        )

    fun importDuplicate(importTaskCode: String) =
        cc.miaooo.waves.common.exception.BusinessException(
            cc.miaooo.waves.common.exception.BusinessException.QUOTA_BATCH_IMPORT_DUPLICATE,
            "导入任务码已存在，重复导入整批拒绝: $importTaskCode"
        )

    fun batchNotFound(batchCode: String) =
        cc.miaooo.waves.common.exception.BusinessException(
            cc.miaooo.waves.common.exception.BusinessException.QUOTA_BATCH_NOT_FOUND, "分货批次不存在: $batchCode"
        )

    fun hasActiveOccupation(message: String) =
        cc.miaooo.waves.common.exception.BusinessException(
            cc.miaooo.waves.common.exception.BusinessException.TRANSFER_PLAN_HAS_ACTIVE_OCCUPATION, message
        )

    fun codeDuplicate(message: String) =
        cc.miaooo.waves.common.exception.BusinessException(
            cc.miaooo.waves.common.exception.BusinessException.TRANSFER_PLAN_CODE_DUPLICATE, message
        )
}
