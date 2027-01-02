package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.AccountingPeriodStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.inventory.dto.CostAccountingPeriodResponse
import cc.miaooo.waves.inventory.entity.CostAccountingPeriod
import cc.miaooo.waves.inventory.entity.InventoryCostPeriodSnapshot
import cc.miaooo.waves.inventory.repository.CostAccountingPeriodRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPeriodSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeParseException

/**
 * 成本会计期间关账服务：严格顺序关账并冻结期末存货价格快照作为 CQRS 重放 Checkpoint。
 */
@Service
@Transactional
class CostAccountingPeriodService(
    private val periodRepository: CostAccountingPeriodRepository,
    private val periodSnapshotRepository: InventoryCostPeriodSnapshotRepository,
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val auditService: InventoryCostAuditService,
    private val aggregateLockRegistry: AggregateLockRegistry,
) {

    @Transactional(readOnly = true)
    fun listPeriods(): List<CostAccountingPeriodResponse> =
        periodRepository.findAllOrderByPeriodKeyDesc().map { it.toResponse() }

    @Transactional(readOnly = true)
    fun assertPeriodOpen(periodKey: String) {
        val period = periodRepository.findByPeriodKey(periodKey) ?: return
        if (period.status == AccountingPeriodStatus.CLOSED) {
            throw BusinessException(
                BusinessException.COST_PERIOD_CLOSED,
                "会计期间已关账，禁止追溯重放: periodKey=$periodKey（请改用当期即时重算模式 PROSPECTIVE_CURRENT）",
            )
        }
    }

    fun closePeriod(periodKey: String): CostAccountingPeriodResponse {
        val normalizedKey = periodKey.trim()
        val yearMonth = try {
            YearMonth.parse(normalizedKey)
        } catch (_: DateTimeParseException) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "无效的会计期间格式（应为 yyyy-MM）: $periodKey",
            )
        }

        return aggregateLockRegistry.withCodeLock("COST_PERIOD:$normalizedKey") {
            val existing = periodRepository.findByPeriodKey(normalizedKey)
            if (existing?.status == AccountingPeriodStatus.CLOSED) {
                throw BusinessException(
                    BusinessException.COST_PERIOD_CLOSED,
                    "会计期间已关账，请勿重复操作: periodKey=$normalizedKey",
                )
            }

            // 严格顺序关账校验 1：是否存在更早的未关账期间记录
            if (periodRepository.existsEarlierOpenPeriod(normalizedKey)) {
                throw BusinessException(
                    BusinessException.COST_PERIOD_PREVIOUS_OPEN,
                    "存在尚未关账的更早会计期间，禁止跨期关账: periodKey=$normalizedKey",
                )
            }

            // 严格顺序关账校验 2：是否存在更早的凭证流水所属期间尚未关账
            val earlierLedgerPeriods = ledgerRepository.findDistinctPeriodKeysBefore(normalizedKey)
            val unclosedLedgerPeriod = earlierLedgerPeriods.sorted().firstOrNull { earlierKey ->
                periodRepository.findByPeriodKey(earlierKey)?.status != AccountingPeriodStatus.CLOSED
            }
            if (unclosedLedgerPeriod != null) {
                throw BusinessException(
                    BusinessException.COST_PERIOD_PREVIOUS_OPEN,
                    "更早会计期间 $unclosedLedgerPeriod 存在成本凭证但尚未关账，禁止跨期关账: periodKey=$normalizedKey",
                )
            }

            val allSnapshots = snapshotRepository.findAll()
            var totalValue = InventoryWacCalculator.ZERO_AMOUNT
            allSnapshots.forEach { snap ->
                totalValue = InventoryWacCalculator.roundAmount(totalValue.add(snap.totalCostBase))
                val existingSnap = periodSnapshotRepository.findByPeriodKeyAndWarehouseCodeAndSkuCode(
                    normalizedKey,
                    snap.warehouseCode,
                    snap.skuCode,
                )
                val target = existingSnap ?: InventoryCostPeriodSnapshot().apply {
                    this.periodKey = normalizedKey
                    this.warehouseCode = snap.warehouseCode
                    this.skuCode = snap.skuCode
                }
                target.onHandQty = snap.onHandQty
                target.totalCostBase = snap.totalCostBase
                target.movingAvgUnitCost = snap.movingAvgUnitCost
                target.lastLedgerSeq = snap.lastLedgerSeq
                target.projectionEpoch = snap.projectionEpoch
                periodSnapshotRepository.save(target)
            }

            val now = LocalDateTime.now()
            val closedBy = AuthContextHolder.get()?.let { it.userCode ?: it.username } ?: "SYSTEM"
            val period = existing ?: CostAccountingPeriod().apply {
                this.periodKey = normalizedKey
                this.periodStart = yearMonth.atDay(1)
                this.periodEnd = yearMonth.atEndOfMonth()
            }
            period.status = AccountingPeriodStatus.CLOSED
            period.closedBy = closedBy
            period.closedAt = now
            period.snapshotCount = allSnapshots.size
            period.totalInventoryValueBase = totalValue
            val saved = periodRepository.save(period)

            val systemState = InventoryCostAuditService.SnapshotState(
                onHandQty = allSnapshots.sumOf { it.onHandQty },
                totalCostBase = totalValue,
                movingAvgUnitCost = InventoryWacCalculator.ZERO_UNIT_COST,
                snapshotVersion = allSnapshots.size.toLong(),
                projectionEpoch = 0L,
            )
            auditService.append(
                warehouseCode = SYSTEM_WAREHOUSE_CODE,
                skuCode = "PERIOD:$normalizedKey",
                actionType = "PERIOD_CLOSED",
                sourceDocType = "ACCOUNTING_PERIOD",
                sourceDocCode = normalizedKey,
                before = systemState,
                after = systemState,
                deltaQty = 0,
                deltaCostBase = InventoryWacCalculator.ZERO_AMOUNT,
                reasonCode = "PERIOD_CLOSE",
                reasonDetail = "会计期间 $normalizedKey 关账冻结，快照数=${allSnapshots.size}，存货总值=$totalValue",
                operatorIdOverride = closedBy,
            )
            saved.toResponse()
        }
    }

    private fun CostAccountingPeriod.toResponse() = CostAccountingPeriodResponse(
        id = id,
        periodKey = periodKey,
        periodStart = periodStart,
        periodEnd = periodEnd,
        status = status,
        closedBy = closedBy,
        closedAt = closedAt,
        snapshotCount = snapshotCount,
        totalInventoryValueBase = totalInventoryValueBase,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    companion object {
        const val SYSTEM_WAREHOUSE_CODE = "ALL"
    }
}
