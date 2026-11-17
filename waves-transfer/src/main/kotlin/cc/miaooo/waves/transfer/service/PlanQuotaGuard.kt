package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.transfer.entity.TransferPlan
import cc.miaooo.waves.transfer.entity.WarehouseSkuKey
import org.springframework.stereotype.Component

/**
 * 活跃额度占用投影端口（跨聚合读白名单，主文档 §8 / C1-3 ①）：
 * 占用的拥有方是调拨单聚合（QuotaFlow 流水），经 TransferOrderRepository.sumActiveOccupationByPlan 投影。
 */
fun interface ActiveQuotaOccupation {
    fun sumByPlan(planCode: String): Map<WarehouseSkuKey, Int>
}

@Component
class QuotaFlowActiveOccupation(
    private val transferOrderRepository: cc.miaooo.waves.transfer.repository.TransferOrderRepository,
) : ActiveQuotaOccupation {
    override fun sumByPlan(planCode: String): Map<WarehouseSkuKey, Int> =
        transferOrderRepository.sumActiveOccupationByPlan(planCode)
}

/**
 * 计划额度守卫（领域服务，主文档 §7）：
 * 调拨单确认时校验「计划存在且状态 ∈ {SUBMITTED, PERFORMING}（5024）、
 * 每条货物行命中计划批次行的 (toWarehouseCode, skuCode) 键，
 * 且 Σ活跃占用 + 本次量 ≤ Σ批次行量（5025）」。
 * 第 2 步（#43）在调拨单 confirm 事务内、planCode 粒度锁内调用（INV-G1）。
 */
@Component
class PlanQuotaGuard(
    private val activeQuotaOccupation: ActiveQuotaOccupation,
) {

    /** 余量（INV-P6：Σ批次行 − Σ活跃占用，实时计算不落库） */
    fun remaining(plan: TransferPlan): Map<WarehouseSkuKey, Int> {
        val batchSum = plan.batches
            .flatMap { it.lines }
            .groupBy({ WarehouseSkuKey(it.toWarehouseCode, it.skuCode) }) { it.quantity }
            .mapValues { (_, v) -> v.sum() }
        val occupied = activeQuotaOccupation.sumByPlan(plan.transferPlanCode)
        return batchSum.mapValues { (key, total) -> total - (occupied[key] ?: 0) }
    }

    /** 确认守卫：校验本次占用可全额命中余量；不满足抛 5024/5025 */
    fun checkConfirmable(plan: TransferPlan, requested: Map<WarehouseSkuKey, Int>) {
        if (plan.status !in setOf(
                cc.miaooo.waves.common.enum.TransferPlanStatus.SUBMITTED,
                cc.miaooo.waves.common.enum.TransferPlanStatus.PERFORMING,
            )
        ) {
            throw BusinessException(
                BusinessException.TRANSFER_PLAN_STATUS_INVALID,
                "计划状态 ${plan.status} 不允许占用额度"
            )
        }
        val remaining = remaining(plan)
        requested.forEach { (key, qty) ->
            val available = remaining[key]
            if (available == null || available < qty) {
                throw BusinessException(
                    BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT,
                    "计划额度不足或未命中批次键: $key（需要 $qty，剩余 ${available ?: 0}）"
                )
            }
        }
    }
}
