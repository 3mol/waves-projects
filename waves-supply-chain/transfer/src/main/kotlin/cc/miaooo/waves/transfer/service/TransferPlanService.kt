package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.transfer.dto.CreateTransferPlanRequest
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchItem
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchRequest
import cc.miaooo.waves.transfer.dto.ImportQuotaBatchResult
import cc.miaooo.waves.transfer.dto.QuotaBatchResponse
import cc.miaooo.waves.transfer.dto.QuotaLineResponse
import cc.miaooo.waves.transfer.dto.QuotaRemainingResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
import cc.miaooo.waves.transfer.dto.TransferPlanResponse
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuotaLineInput
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.entity.WarehouseSkuKey
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 调拨计划应用服务（docs/transfer-ddd/01-plan-aggregate.md §7/§11）：
 * 加载聚合 → 调命令 → 保存 → 事务提交后发布事件。
 * 批量导入按聚合实例逐个处理（C2），不存在大事务形态。
 */
@Service
@Transactional
class TransferPlanService(
    private val transferPlanRepository: TransferPlanRepository,
    private val planQuotaGuard: PlanQuotaGuard,
    private val activeQuotaOccupation: ActiveQuotaOccupation,
    private val eventPublisher: EventPublisher,
) {

    fun create(request: CreateTransferPlanRequest): TransferPlanResponse {
        if (transferPlanRepository.existsByCode(request.transferPlanCode)) {
            throw BusinessException(
                BusinessException.TRANSFER_PLAN_CODE_DUPLICATE,
                "调拨计划编码已存在: ${request.transferPlanCode}"
            )
        }
        val plan = TransferPlan.create(request.transferPlanCode, request.remark)
        return toResponse(transferPlanRepository.save(plan))
    }

    fun list(
        pageable: Pageable,
        statuses: List<TransferPlanStatus>? = null,
    ): PageResponse<TransferPlanResponse> {
        val page = statuses?.takeIf { it.isNotEmpty() }
            ?.let { transferPlanRepository.findByStatusIn(it, pageable) }
            ?: transferPlanRepository.findAll(pageable)
        return page.toResponse(::toResponse)
    }

    /** stats 端点（页面契约四件套之二）：按状态计数 + 域特有指标。 */
    fun stats(): TransferOrderStatsResponse {
        val byStatus = TransferPlanStatus.entries.associate { it.name to transferPlanRepository.countByStatus(it) }
        return TransferOrderStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun getByCode(code: String): TransferPlanResponse = toResponse(load(code))

    fun remaining(code: String): List<QuotaRemainingResponse> =
        planQuotaGuard.remaining(load(code))
            .map { (key, qty) -> QuotaRemainingResponse(key.warehouseCode, key.skuCode, qty) }
            .sortedWith(compareBy({ it.toWarehouseCode }, { it.skuCode }))

    fun submit(code: String): TransferPlanResponse = runCommand(code) { it.submit(Operator()) }

    fun finish(code: String): TransferPlanResponse = runCommand(code) { it.finish(Operator()) }

    fun cancel(code: String): TransferPlanResponse = runCommand(code) {
        it.cancel(Operator(), activeOccupation(it.transferPlanCode))
    }

    /** 单计划单批导入（单聚合原子接口，C2-4） */
    fun importBatch(code: String, request: ImportQuotaBatchRequest): TransferPlanResponse =
        runCommand(code) { plan ->
            checkImportTaskCodeUnused(request.importTaskCode)
            plan.importQuotaBatch(request.importTaskCode, request.lines.map {
                QuotaLineInput(it.toWarehouseCode, it.skuCode, it.quantity)
            }, Operator())
        }

    /**
     * 批量导入入口（§7）：应用层按 transferPlanCode 分组、逐计划逐批处理，
     * 逐条收集结果，失败条目不影响成功条目（C2-2/C2-3）。
     */
    @Transactional
    fun importBatches(items: List<ImportQuotaBatchItem>): List<ImportQuotaBatchResult> =
        items.map { item ->
            try {
                importBatch(
                    item.transferPlanCode,
                    ImportQuotaBatchRequest(item.importTaskCode, item.lines),
                )
                ImportQuotaBatchResult(item.transferPlanCode, item.importTaskCode, succeeded = true)
            } catch (e: BusinessException) {
                ImportQuotaBatchResult(
                    item.transferPlanCode, item.importTaskCode,
                    succeeded = false, code = e.code, message = e.message,
                )
            }
        }

    fun removeBatch(code: String, batchCode: String): TransferPlanResponse =
        runCommand(code) { it.removeQuotaBatch(batchCode, activeOccupation(it.transferPlanCode), Operator()) }

    // ———— 内部 ————

    private fun runCommand(code: String, command: (TransferPlan) -> Unit): TransferPlanResponse {
        val plan = load(code)
        command(plan)
        val saved = transferPlanRepository.save(plan)
        DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
        return toResponse(saved)
    }

    private fun load(code: String): TransferPlan =
        transferPlanRepository.findByCode(code)
            ?: throw BusinessException(
                BusinessException.TRANSFER_PLAN_NOT_FOUND, "调拨计划不存在: $code"
            )

    /** 导入幂等（INV-P4）：仓储全局查重，DB 唯一索引兜底 */
    private fun checkImportTaskCodeUnused(importTaskCode: String) {
        if (transferPlanRepository.existsByImportTaskCode(importTaskCode)) {
            throw BusinessException(
                BusinessException.QUOTA_BATCH_IMPORT_DUPLICATE,
                "导入任务码已存在，重复导入整批拒绝: $importTaskCode"
            )
        }
    }

    /** 活跃额度占用投影（#42 恒空；#43 起接入调拨单侧 sumActiveOccupationByPlan） */
    private fun activeOccupation(planCode: String): Map<WarehouseSkuKey, Int> =
        activeQuotaOccupation.sumByPlan(planCode)

    private fun toResponse(plan: TransferPlan): TransferPlanResponse = TransferPlanResponse(
        transferPlanCode = plan.transferPlanCode,
        status = plan.status.name,
        remark = plan.remark,
        batches = plan.batches.map { batch ->
            QuotaBatchResponse(
                batchCode = batch.batchCode,
                importTaskCode = batch.importTaskCode,
                lines = batch.lines.map { QuotaLineResponse(it.toWarehouseCode, it.skuCode, it.quantity) },
            )
        },
        createdAt = plan.createdAt,
        updatedAt = plan.updatedAt,
    )
}
