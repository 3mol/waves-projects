package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.inventory.dto.CostSnapshotPreview
import cc.miaooo.waves.inventory.dto.ProjectionRebuildResponse
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPeriodSnapshotRepository
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * CQRS 读侧投影重放器（RETROACTIVE_REPLAY 模式核心）：
 * - 从最近已 CLOSED 的 `inventory_cost_period_snapshot` Checkpoint 起步；
 * - 按 `(effectiveTargetSeq ?: ledgerSeq, isAdjustment, ledgerSeq)` 确定性重演未关账期全部凭证；
 * - 生成 `projectionEpoch + 1` 全新价格快照时间线，旧 Epoch 仅翻标 `is_active = false, superseded_by_epoch = newEpoch`；
 * - 自动汇总历史出库新旧 COGS 差额入 `cost_variance_entry(RETROACTIVE_COGS_ADJUSTMENT)`。
 */
@Service
@Transactional
class InventoryCostProjectionRebuilder @Autowired constructor(
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val priceSnapshotRepository: InventoryCostPriceSnapshotRepository,
    private val periodSnapshotRepository: InventoryCostPeriodSnapshotRepository,
    private val varianceRepository: CostVarianceEntryRepository,
    private val auditService: InventoryCostAuditService,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val meterRegistry: MeterRegistry? = null,
) {

    private data class ReplayedStep(
        val ledger: InventoryCostLedger,
        val qtyBefore: Int,
        val totalBefore: BigDecimal,
        val unitBefore: BigDecimal,
        val qtyAfter: Int,
        val totalAfter: BigDecimal,
        val unitAfter: BigDecimal,
        val cogsDelta: BigDecimal,
    )

    fun rebuild(
        warehouseCode: String,
        skuCode: String,
        dryRun: Boolean = false,
        triggeringAdjustmentCode: String? = null,
        reasonCode: String = "PROJECTION_REBUILD",
        reasonDetail: String = "未关账期 CQRS 投影重放",
        operatorIdOverride: String? = null,
    ): ProjectionRebuildResponse = aggregateLockRegistry.withCodeLock("COST:$warehouseCode:$skuCode") {
        val startedAtNanos = System.nanoTime()
        val snapshot = snapshotRepository.findByWarehouseCodeAndSkuCodeForUpdate(warehouseCode, skuCode)
            ?: snapshotRepository.save(
                InventoryCostSnapshot().apply {
                    this.warehouseCode = warehouseCode
                    this.skuCode = skuCode
                    this.onHandQty = 0
                    this.totalCostBase = InventoryWacCalculator.ZERO_AMOUNT
                    this.movingAvgUnitCost = InventoryWacCalculator.ZERO_UNIT_COST
                    this.lastLedgerSeq = 0L
                    this.snapshotVersion = 0L
                    this.projectionEpoch = 1L
                },
            )

        val beforeAudit = InventoryCostAuditService.SnapshotState(
            onHandQty = snapshot.onHandQty,
            totalCostBase = snapshot.totalCostBase,
            movingAvgUnitCost = snapshot.movingAvgUnitCost,
            snapshotVersion = snapshot.snapshotVersion,
            projectionEpoch = snapshot.projectionEpoch,
        )
        val beforePreview = beforeAudit.toPreview()

        val checkpoint = periodSnapshotRepository.findLatestForWarehouseAndSku(warehouseCode, skuCode)
        val checkpointSeq = checkpoint?.lastLedgerSeq ?: 0L
        var state = if (checkpoint != null) {
            InventoryWacCalculator.CostState(
                qty = checkpoint.onHandQty,
                totalCostBase = InventoryWacCalculator.roundAmount(checkpoint.totalCostBase),
                unitCost = InventoryWacCalculator.roundUnitCost(checkpoint.movingAvgUnitCost),
            )
        } else {
            InventoryWacCalculator.CostState(
                qty = 0,
                totalCostBase = InventoryWacCalculator.ZERO_AMOUNT,
                unitCost = InventoryWacCalculator.ZERO_UNIT_COST,
            )
        }

        val ledgers = ledgerRepository
            .findByWarehouseCodeAndSkuCodeAndLedgerSeqGreaterThanOrderByLedgerSeqAsc(warehouseCode, skuCode, checkpointSeq)
            .sortedWith(
                compareBy<InventoryCostLedger>(
                    { it.effectiveTargetSeq ?: it.ledgerSeq },
                    { if (it.effectiveTargetSeq == null) 0 else 1 },
                    { it.ledgerSeq },
                ),
            )

        var totalCogsDelta = InventoryWacCalculator.ZERO_AMOUNT
        val steps = mutableListOf<ReplayedStep>()

        ledgers.forEach { ledger ->
            val q0 = state.qty
            val c0 = state.totalCostBase
            val p0 = state.unitCost

            val (nextState, cogsDelta) = replaySingleLedger(state, ledger)
            state = nextState
            totalCogsDelta = InventoryWacCalculator.roundAmount(totalCogsDelta.add(cogsDelta))
            steps.add(
                ReplayedStep(
                    ledger = ledger,
                    qtyBefore = q0,
                    totalBefore = c0,
                    unitBefore = p0,
                    qtyAfter = state.qty,
                    totalAfter = state.totalCostBase,
                    unitAfter = state.unitCost,
                    cogsDelta = cogsDelta,
                ),
            )
        }

        val prevEpoch = snapshot.projectionEpoch
        val newEpoch = prevEpoch + 1L
        val maxSeq = ledgers.maxOfOrNull { it.ledgerSeq } ?: snapshot.lastLedgerSeq
        val newVersion = steps.size.toLong()
        val afterAudit = InventoryCostAuditService.SnapshotState(
            onHandQty = state.qty,
            totalCostBase = state.totalCostBase,
            movingAvgUnitCost = state.unitCost,
            snapshotVersion = newVersion,
            projectionEpoch = newEpoch,
        )

        if (dryRun) {
            return@withCodeLock ProjectionRebuildResponse(
                dryRun = true,
                warehouseCode = warehouseCode,
                skuCode = skuCode,
                checkpointPeriodKey = checkpoint?.periodKey,
                checkpointLedgerSeq = checkpointSeq,
                replayedLedgerCount = steps.size,
                previousEpoch = prevEpoch,
                newEpoch = newEpoch,
                cogsDeltaBase = totalCogsDelta,
                before = beforePreview,
                after = afterAudit.toPreview(),
            )
        }

        priceSnapshotRepository.markActiveSuperseded(warehouseCode, skuCode, newEpoch)

        val deltaQty = state.qty - beforeAudit.onHandQty
        val deltaCost = InventoryWacCalculator.roundAmount(state.totalCostBase.subtract(beforeAudit.totalCostBase))
        val audit = auditService.append(
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            actionType = "PROJECTION_REBUILT",
            sourceDocType = if (triggeringAdjustmentCode != null) "COST_ADJUSTMENT" else "PROJECTION_REBUILD",
            sourceDocCode = triggeringAdjustmentCode ?: "$warehouseCode:$skuCode:E$newEpoch",
            before = beforeAudit,
            after = afterAudit,
            deltaQty = deltaQty,
            deltaCostBase = deltaCost,
            varianceAmountBase = totalCogsDelta,
            reasonCode = reasonCode,
            reasonDetail = "$reasonDetail (epoch $prevEpoch -> $newEpoch, replayed=${steps.size}, cogsDelta=$totalCogsDelta)",
            adjustmentCode = triggeringAdjustmentCode,
            operatorIdOverride = operatorIdOverride,
        )

        steps.forEachIndexed { idx, step ->
            priceSnapshotRepository.save(
                InventoryCostPriceSnapshot().apply {
                    this.warehouseCode = warehouseCode
                    this.skuCode = skuCode
                    this.projectionEpoch = newEpoch
                    this.snapshotVersion = (idx + 1).toLong()
                    this.ledgerSeq = step.ledger.ledgerSeq
                    this.ledgerId = step.ledger.id ?: 0L
                    this.effectiveAt = step.ledger.occurredAt
                    this.changeType = step.ledger.entryType.name
                    this.qtyBefore = step.qtyBefore
                    this.qtyAfter = step.qtyAfter
                    this.totalCostBefore = step.totalBefore
                    this.totalCostAfter = step.totalAfter
                    this.unitCostBefore = step.unitBefore
                    this.unitCostAfter = step.unitAfter
                    this.isActive = true
                    this.adjustmentCode = if (step.ledger.effectiveTargetSeq != null) triggeringAdjustmentCode else null
                    this.auditCode = audit.auditCode
                },
            )
        }

        snapshot.onHandQty = state.qty
        snapshot.totalCostBase = state.totalCostBase
        snapshot.movingAvgUnitCost = state.unitCost
        snapshot.lastLedgerSeq = maxSeq
        snapshot.snapshotVersion = newVersion
        snapshot.projectionEpoch = newEpoch
        snapshot.lastCostChangeAt = LocalDateTime.now()
        snapshotRepository.save(snapshot)

        if (totalCogsDelta.signum() != 0) {
            val periodKey = (ledgers.lastOrNull()?.occurredAt ?: LocalDateTime.now()).format(PERIOD_FORMATTER)
            varianceRepository.save(
                CostVarianceEntry().apply {
                    this.varianceCode = "CV-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
                    this.warehouseCode = warehouseCode
                    this.skuCode = skuCode
                    this.periodKey = periodKey
                    this.varianceType = CostVarianceType.RETROACTIVE_COGS_ADJUSTMENT
                    this.amountBase = totalCogsDelta
                    this.sourceDocType = "PROJECTION_REBUILD"
                    this.sourceDocCode = triggeringAdjustmentCode ?: "$warehouseCode:$skuCode:E$newEpoch"
                    this.adjustmentCode = triggeringAdjustmentCode
                    this.remark = "CQRS 重放 epoch $prevEpoch -> $newEpoch 历史出库 COGS 调整额"
                },
            )
            meterRegistry?.counter(
                "waves_inventory_cost_variance_amount_base_total",
                "variance_type", CostVarianceType.RETROACTIVE_COGS_ADJUSTMENT.name,
                "warehouse", warehouseCode,
            )?.increment(totalCogsDelta.abs().toDouble())
        }

        meterRegistry?.timer(
            "waves_inventory_cost_projection_rebuild_duration",
            "warehouse", warehouseCode,
        )?.record(Duration.ofNanos(System.nanoTime() - startedAtNanos))

        ProjectionRebuildResponse(
            dryRun = false,
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            checkpointPeriodKey = checkpoint?.periodKey,
            checkpointLedgerSeq = checkpointSeq,
            replayedLedgerCount = steps.size,
            previousEpoch = prevEpoch,
            newEpoch = newEpoch,
            cogsDeltaBase = totalCogsDelta,
            before = beforePreview,
            after = afterAudit.toPreview(),
            auditCode = audit.auditCode,
        )
    }

    private fun replaySingleLedger(
        state: InventoryWacCalculator.CostState,
        ledger: InventoryCostLedger,
    ): Pair<InventoryWacCalculator.CostState, BigDecimal> = when (ledger.entryType) {
        CostLedgerEntryType.PURCHASE_INBOUND,
        CostLedgerEntryType.TRANSFER_IN,
        CostLedgerEntryType.RETURN_INBOUND,
        CostLedgerEntryType.STOCK_ADJUST_IN,
        -> {
            val wac = InventoryWacCalculator.applyInbound(state, ledger.qtyDelta, ledger.costDeltaBase)
            InventoryWacCalculator.CostState(wac.qtyAfter, wac.totalCostAfter, wac.unitCostAfter) to
                InventoryWacCalculator.ZERO_AMOUNT
        }

        CostLedgerEntryType.SALES_OUTBOUND,
        CostLedgerEntryType.TRANSFER_OUT,
        CostLedgerEntryType.STOCK_ADJUST_OUT,
        -> {
            val qtyOut = (-ledger.qtyDelta).coerceAtLeast(1)
            val wac = InventoryWacCalculator.applyOutbound(state, qtyOut)
            val oldCogs = InventoryWacCalculator.roundAmount(ledger.costDeltaBase.abs())
            val newCogs = InventoryWacCalculator.roundAmount(wac.costDeltaBase.abs())
            val cogsDelta = InventoryWacCalculator.roundAmount(newCogs.subtract(oldCogs))
            InventoryWacCalculator.CostState(wac.qtyAfter, wac.totalCostAfter, wac.unitCostAfter) to cogsDelta
        }

        CostLedgerEntryType.PURCHASE_RETURN_OUT -> {
            val qtyOut = (-ledger.qtyDelta).coerceAtLeast(1)
            val retCost = InventoryWacCalculator.roundAmount(ledger.originalAmount?.abs() ?: ledger.costDeltaBase.abs())
            val wac = InventoryWacCalculator.applyPurchaseReturn(state, qtyOut, retCost)
            InventoryWacCalculator.CostState(wac.qtyAfter, wac.totalCostAfter, wac.unitCostAfter) to
                InventoryWacCalculator.ZERO_AMOUNT
        }

        CostLedgerEntryType.RED_REVERSAL -> {
            val q1 = (state.qty + ledger.qtyDelta).coerceAtLeast(0)
            val c1 = InventoryWacCalculator.roundAmount(state.totalCostBase.add(ledger.costDeltaBase))
            val safeC1 = if (q1 == 0 || c1 < BigDecimal.ZERO) InventoryWacCalculator.ZERO_AMOUNT else c1
            val p1 = if (q1 > 0 && safeC1.signum() > 0) {
                InventoryWacCalculator.roundUnitCost(
                    safeC1.divide(BigDecimal.valueOf(q1.toLong()), InventoryWacCalculator.UNIT_COST_SCALE, RoundingMode.HALF_UP),
                )
            } else if (q1 == 0) {
                state.unitCost
            } else {
                InventoryWacCalculator.ZERO_UNIT_COST
            }
            InventoryWacCalculator.CostState(q1, safeC1, p1) to InventoryWacCalculator.ZERO_AMOUNT
        }

        CostLedgerEntryType.BLUE_DEDUCTION,
        CostLedgerEntryType.BLUE_SUPPLEMENT,
        CostLedgerEntryType.MANUAL_REVALUATION,
        -> {
            val adj = InventoryWacCalculator.calculateProspectiveAdjustment(
                state = state,
                deltaQty = ledger.qtyDelta,
                deltaCostBase = ledger.costDeltaBase,
                strategy = CostSnapshotAllocationStrategy.ABSORB_ALL_WITH_FLOOR,
            )
            InventoryWacCalculator.CostState(adj.qtyAfter, adj.totalCostAfter, adj.unitCostAfter) to
                InventoryWacCalculator.ZERO_AMOUNT
        }
    }

    private fun InventoryCostAuditService.SnapshotState.toPreview() = CostSnapshotPreview(
        onHandQty = onHandQty,
        totalCostBase = totalCostBase,
        movingAvgUnitCost = movingAvgUnitCost,
        snapshotVersion = snapshotVersion,
        projectionEpoch = projectionEpoch,
    )

    companion object {
        private val PERIOD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
    }
}
