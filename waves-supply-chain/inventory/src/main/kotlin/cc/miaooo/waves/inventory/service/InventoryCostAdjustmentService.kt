package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.enum.CostAdjustmentMode
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.CostSnapshotAllocationStrategy
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.InventoryCostChanged
import cc.miaooo.waves.common.event.InventoryCostChangedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.inventory.dto.BlueCostAdjustmentRequest
import cc.miaooo.waves.inventory.dto.CostAdjustmentExecutionResponse
import cc.miaooo.waves.inventory.dto.CostSnapshotPreview
import cc.miaooo.waves.inventory.dto.ManualRevaluationRequest
import cc.miaooo.waves.inventory.dto.RedReversalRequest
import cc.miaooo.waves.inventory.dto.RedReverseAndRepostRequest
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 红冲 / 蓝减 / 蓝补 / 原子红冲+蓝补 / 人工重估核心命令服务。
 * 支持 `dryRun = true` 无副作用试算预览，与 `PROSPECTIVE_CURRENT` / `RETROACTIVE_REPLAY` 双模式。
 */
@Service
@Transactional
class InventoryCostAdjustmentService @Autowired constructor(
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val priceSnapshotRepository: InventoryCostPriceSnapshotRepository,
    private val adjustmentRepository: InventoryCostAdjustmentRepository,
    private val varianceRepository: CostVarianceEntryRepository,
    private val auditService: InventoryCostAuditService,
    private val periodService: CostAccountingPeriodService,
    private val projectionRebuilder: InventoryCostProjectionRebuilder,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val eventPublisher: EventPublisher? = null,
    private val meterRegistry: MeterRegistry? = null,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun applyRedReversal(
        request: RedReversalRequest,
        operatorIdOverride: String? = null,
    ): CostAdjustmentExecutionResponse {
        val target = ledgerRepository.findById(request.targetLedgerId)
            ?: throw BusinessException(
                BusinessException.COST_LEDGER_NOT_FOUND,
                "待红冲的成本凭证不存在: ledgerId=${request.targetLedgerId}",
            )
        if (ledgerRepository.findByReversalOfLedgerId(request.targetLedgerId) != null) {
            throw BusinessException(
                BusinessException.COST_ALREADY_REVERSED,
                "该成本凭证已被红冲，请勿重复冲销: ledgerId=${request.targetLedgerId}",
            )
        }
        val adjustmentCode = resolveAdjustmentCode(request.adjustmentCode)
        ensureAdjustmentCodeUnique(adjustmentCode)

        if (target.qtyDelta <= 0) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "仅支持红冲正向入库凭证: ledgerId=${target.id}, qtyDelta=${target.qtyDelta}",
            )
        }
        val reverseQty = request.reverseQty ?: target.qtyDelta
        if (reverseQty <= 0 || reverseQty > target.qtyDelta) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "红冲数量非法: reverseQty=$reverseQty, 原凭证数量=${target.qtyDelta}",
            )
        }
        if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY) {
            periodService.assertPeriodOpen(target.periodKey)
        }

        val reverseCostBase = if (reverseQty == target.qtyDelta) {
            InventoryWacCalculator.roundAmount(target.costDeltaBase).negate()
        } else {
            InventoryWacCalculator.roundAmount(
                target.costDeltaBase
                    .multiply(BigDecimal.valueOf(reverseQty.toLong()))
                    .divide(BigDecimal.valueOf(target.qtyDelta.toLong()), InventoryWacCalculator.AMOUNT_SCALE, RoundingMode.HALF_UP),
            ).negate()
        }
        val deltaQty = -reverseQty
        val effectiveOrigBatchQty = request.originalBatchQty ?: target.qtyDelta

        return aggregateLockRegistry.withCodeLock("COST:${target.warehouseCode}:${target.skuCode}") {
            val snapshot = getOrCreateSnapshot(target.warehouseCode, target.skuCode)
            val before = snapshot.toAuditState()

            if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY) {
                if (request.dryRun) {
                    val tempLedger = buildLedgerEntity(
                        snapshot = snapshot,
                        entryType = CostLedgerEntryType.RED_REVERSAL,
                        sourceDocType = request.sourceDocType ?: target.sourceDocType,
                        sourceDocCode = request.sourceDocCode ?: target.sourceDocCode,
                        idempotencyKey = "DRY:$adjustmentCode",
                        qtyDelta = deltaQty,
                        costDeltaBase = reverseCostBase,
                        unitCostApplied = target.unitCostApplied,
                        reversalOfLedgerId = target.id,
                        effectiveTargetSeq = target.ledgerSeq,
                        occurredAt = target.occurredAt,
                        operatorId = operatorIdOverride ?: currentOperatorId(),
                    )
                    val previewAfter = simulateRetroactiveAfter(snapshot, tempLedger)
                    return@withCodeLock CostAdjustmentExecutionResponse(
                        dryRun = true,
                        adjustmentCode = adjustmentCode,
                        warehouseCode = target.warehouseCode,
                        skuCode = target.skuCode,
                        adjustmentType = CostAdjustmentType.RED_REVERSAL,
                        adjustmentMode = request.mode,
                        allocationStrategy = request.allocationStrategy,
                        deltaQty = deltaQty,
                        deltaCostBase = reverseCostBase,
                        absorbedCostBase = reverseCostBase,
                        before = before.toPreview(),
                        after = previewAfter,
                        newProjectionEpoch = snapshot.projectionEpoch + 1L,
                    )
                }

                val operatorId = operatorIdOverride ?: currentOperatorId()
                val ledger = appendLedger(
                    snapshot = snapshot,
                    entryType = CostLedgerEntryType.RED_REVERSAL,
                    sourceDocType = request.sourceDocType ?: target.sourceDocType,
                    sourceDocCode = request.sourceDocCode ?: target.sourceDocCode,
                    idempotencyKey = "ADJ:$adjustmentCode:RED",
                    qtyDelta = deltaQty,
                    costDeltaBase = reverseCostBase,
                    unitCostApplied = target.unitCostApplied,
                    reversalOfLedgerId = target.id,
                    effectiveTargetSeq = target.ledgerSeq,
                    occurredAt = target.occurredAt,
                    operatorId = operatorId,
                )
                val rebuild = projectionRebuilder.rebuild(
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    dryRun = false,
                    triggeringAdjustmentCode = adjustmentCode,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorIdOverride = operatorId,
                )
                saveAdjustmentRecord(
                    adjustmentCode = adjustmentCode,
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    adjustmentMode = request.mode,
                    allocationStrategy = null,
                    sourceDocType = request.sourceDocType ?: target.sourceDocType,
                    sourceDocCode = request.sourceDocCode ?: target.sourceDocCode,
                    targetLedgerId = target.id,
                    batchAdjustCode = null,
                    originalBatchQty = effectiveOrigBatchQty,
                    deltaQty = deltaQty,
                    deltaCostBase = reverseCostBase,
                    absorbedCostBase = reverseCostBase,
                    varianceCostBase = rebuild.cogsDeltaBase,
                    periodKey = target.periodKey,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorId = operatorId,
                    auditCode = rebuild.auditCode.orEmpty(),
                )
                recordMetric(CostAdjustmentType.RED_REVERSAL, request.mode)
                publishCostChanged(snapshot, ledger)
                return@withCodeLock CostAdjustmentExecutionResponse(
                    dryRun = false,
                    adjustmentCode = adjustmentCode,
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    adjustmentMode = request.mode,
                    deltaQty = deltaQty,
                    deltaCostBase = reverseCostBase,
                    absorbedCostBase = reverseCostBase,
                    retroactiveCogsAdjustmentBase = rebuild.cogsDeltaBase,
                    before = before.toPreview(),
                    after = rebuild.after,
                    ledgerId = ledger.id,
                    auditCode = rebuild.auditCode,
                    newProjectionEpoch = rebuild.newEpoch,
                )
            }

            // PROSPECTIVE_CURRENT
            val calc = InventoryWacCalculator.calculateProspectiveAdjustment(
                state = snapshot.toCostState(),
                deltaQty = deltaQty,
                deltaCostBase = reverseCostBase,
                strategy = request.allocationStrategy,
                originalBatchQty = effectiveOrigBatchQty,
            )
            executeProspective(
                dryRun = request.dryRun,
                adjustmentCode = adjustmentCode,
                snapshot = snapshot,
                before = before,
                adjustmentType = CostAdjustmentType.RED_REVERSAL,
                ledgerEntryType = CostLedgerEntryType.RED_REVERSAL,
                strategy = request.allocationStrategy,
                sourceDocType = request.sourceDocType ?: target.sourceDocType,
                sourceDocCode = request.sourceDocCode ?: target.sourceDocCode,
                targetLedgerId = target.id,
                reversalOfLedgerId = target.id,
                originalBatchQty = effectiveOrigBatchQty,
                deltaQty = deltaQty,
                deltaCostBase = reverseCostBase,
                calc = calc,
                reasonCode = request.reasonCode,
                reasonDetail = request.reasonDetail,
                operatorId = operatorIdOverride ?: currentOperatorId(),
            )
        }
    }

    fun applyBlueAdjustment(
        request: BlueCostAdjustmentRequest,
        operatorIdOverride: String? = null,
    ): CostAdjustmentExecutionResponse {
        val adjustmentCode = resolveAdjustmentCode(request.adjustmentCode)
        ensureAdjustmentCodeUnique(adjustmentCode)

        val deltaCost = InventoryWacCalculator.roundAmount(request.deltaCostBase)
        when (request.adjustmentType) {
            CostAdjustmentType.BLUE_DEDUCTION -> if (deltaCost >= BigDecimal.ZERO) {
                throw BusinessException(
                    BusinessException.COST_ADJUSTMENT_INVALID,
                    "蓝减调整金额必须小于 0: deltaCostBase=$deltaCost",
                )
            }

            CostAdjustmentType.BLUE_SUPPLEMENT -> if (deltaCost <= BigDecimal.ZERO) {
                throw BusinessException(
                    BusinessException.COST_ADJUSTMENT_INVALID,
                    "蓝补调整金额必须大于 0: deltaCostBase=$deltaCost",
                )
            }

            else -> throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "蓝减/蓝补接口仅支持 BLUE_DEDUCTION 或 BLUE_SUPPLEMENT: ${request.adjustmentType}",
            )
        }

        val entryType = if (request.adjustmentType == CostAdjustmentType.BLUE_DEDUCTION) {
            CostLedgerEntryType.BLUE_DEDUCTION
        } else {
            CostLedgerEntryType.BLUE_SUPPLEMENT
        }
        val targetLedger = request.targetLedgerId?.let { id ->
            ledgerRepository.findById(id) ?: throw BusinessException(
                BusinessException.COST_LEDGER_NOT_FOUND,
                "关联成本凭证不存在: ledgerId=$id",
            )
        }
        if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY) {
            if (targetLedger == null) {
                throw BusinessException(
                    BusinessException.COST_ADJUSTMENT_INVALID,
                    "RETROACTIVE_REPLAY 模式必须指定 targetLedgerId",
                )
            }
            periodService.assertPeriodOpen(targetLedger.periodKey)
        }

        val docCode = request.sourceDocCode.ifBlank { adjustmentCode }
        val effectiveOrigBatchQty = request.originalBatchQty ?: targetLedger?.qtyDelta?.takeIf { it > 0 }

        return aggregateLockRegistry.withCodeLock("COST:${request.warehouseCode}:${request.skuCode}") {
            val snapshot = getOrCreateSnapshot(request.warehouseCode, request.skuCode)
            val before = snapshot.toAuditState()

            if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY && targetLedger != null) {
                val operatorId = operatorIdOverride ?: currentOperatorId()
                if (request.dryRun) {
                    val tempLedger = buildLedgerEntity(
                        snapshot = snapshot,
                        entryType = entryType,
                        sourceDocType = request.sourceDocType,
                        sourceDocCode = docCode,
                        idempotencyKey = "DRY:$adjustmentCode",
                        qtyDelta = 0,
                        costDeltaBase = deltaCost,
                        unitCostApplied = InventoryWacCalculator.ZERO_UNIT_COST,
                        effectiveTargetSeq = targetLedger.ledgerSeq,
                        occurredAt = targetLedger.occurredAt,
                        operatorId = operatorId,
                    )
                    val afterPreview = simulateRetroactiveAfter(snapshot, tempLedger)
                    return@withCodeLock CostAdjustmentExecutionResponse(
                        dryRun = true,
                        adjustmentCode = adjustmentCode,
                        warehouseCode = request.warehouseCode,
                        skuCode = request.skuCode,
                        adjustmentType = request.adjustmentType,
                        adjustmentMode = request.mode,
                        allocationStrategy = request.allocationStrategy,
                        deltaQty = 0,
                        deltaCostBase = deltaCost,
                        absorbedCostBase = deltaCost,
                        before = before.toPreview(),
                        after = afterPreview,
                        newProjectionEpoch = snapshot.projectionEpoch + 1L,
                    )
                }

                val ledger = appendLedger(
                    snapshot = snapshot,
                    entryType = entryType,
                    sourceDocType = request.sourceDocType,
                    sourceDocCode = docCode,
                    idempotencyKey = "ADJ:$adjustmentCode:BLUE",
                    qtyDelta = 0,
                    costDeltaBase = deltaCost,
                    unitCostApplied = InventoryWacCalculator.ZERO_UNIT_COST,
                    effectiveTargetSeq = targetLedger.ledgerSeq,
                    occurredAt = targetLedger.occurredAt,
                    operatorId = operatorId,
                )
                val rebuild = projectionRebuilder.rebuild(
                    warehouseCode = request.warehouseCode,
                    skuCode = request.skuCode,
                    dryRun = false,
                    triggeringAdjustmentCode = adjustmentCode,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorIdOverride = operatorId,
                )
                saveAdjustmentRecord(
                    adjustmentCode = adjustmentCode,
                    warehouseCode = request.warehouseCode,
                    skuCode = request.skuCode,
                    adjustmentType = request.adjustmentType,
                    adjustmentMode = request.mode,
                    allocationStrategy = null,
                    sourceDocType = request.sourceDocType,
                    sourceDocCode = docCode,
                    targetLedgerId = targetLedger.id,
                    batchAdjustCode = null,
                    originalBatchQty = effectiveOrigBatchQty,
                    deltaQty = 0,
                    deltaCostBase = deltaCost,
                    absorbedCostBase = deltaCost,
                    varianceCostBase = rebuild.cogsDeltaBase,
                    periodKey = targetLedger.periodKey,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorId = operatorId,
                    auditCode = rebuild.auditCode.orEmpty(),
                )
                recordMetric(request.adjustmentType, request.mode)
                publishCostChanged(snapshot, ledger)
                return@withCodeLock CostAdjustmentExecutionResponse(
                    dryRun = false,
                    adjustmentCode = adjustmentCode,
                    warehouseCode = request.warehouseCode,
                    skuCode = request.skuCode,
                    adjustmentType = request.adjustmentType,
                    adjustmentMode = request.mode,
                    deltaQty = 0,
                    deltaCostBase = deltaCost,
                    absorbedCostBase = deltaCost,
                    retroactiveCogsAdjustmentBase = rebuild.cogsDeltaBase,
                    before = before.toPreview(),
                    after = rebuild.after,
                    ledgerId = ledger.id,
                    auditCode = rebuild.auditCode,
                    newProjectionEpoch = rebuild.newEpoch,
                )
            }

            // PROSPECTIVE_CURRENT
            val calc = InventoryWacCalculator.calculateProspectiveAdjustment(
                state = snapshot.toCostState(),
                deltaQty = 0,
                deltaCostBase = deltaCost,
                strategy = request.allocationStrategy,
                originalBatchQty = effectiveOrigBatchQty,
            )
            executeProspective(
                dryRun = request.dryRun,
                adjustmentCode = adjustmentCode,
                snapshot = snapshot,
                before = before,
                adjustmentType = request.adjustmentType,
                ledgerEntryType = entryType,
                strategy = request.allocationStrategy,
                sourceDocType = request.sourceDocType,
                sourceDocCode = docCode,
                targetLedgerId = targetLedger?.id,
                reversalOfLedgerId = null,
                originalBatchQty = effectiveOrigBatchQty,
                deltaQty = 0,
                deltaCostBase = deltaCost,
                calc = calc,
                reasonCode = request.reasonCode,
                reasonDetail = request.reasonDetail,
                operatorId = operatorIdOverride ?: currentOperatorId(),
            )
        }
    }

    /**
     * 原子「红冲 + 蓝补/重录」：同一把锁与同一本地事务内连续追加红冲与重录凭证，
     * 杜绝并发出库读到中间 `0` 成本窗口。
     */
    fun applyRedReverseAndRepost(
        request: RedReverseAndRepostRequest,
        operatorIdOverride: String? = null,
    ): CostAdjustmentExecutionResponse {
        val target = ledgerRepository.findById(request.targetLedgerId)
            ?: throw BusinessException(
                BusinessException.COST_LEDGER_NOT_FOUND,
                "待红冲的成本凭证不存在: ledgerId=${request.targetLedgerId}",
            )
        if (ledgerRepository.findByReversalOfLedgerId(request.targetLedgerId) != null) {
            throw BusinessException(
                BusinessException.COST_ALREADY_REVERSED,
                "该成本凭证已被红冲，请勿重复冲销: ledgerId=${request.targetLedgerId}",
            )
        }
        if (target.qtyDelta <= 0 || request.newQty <= 0 || request.newTotalCostBase < BigDecimal.ZERO) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "原子红冲+重录参数非法: targetQty=${target.qtyDelta}, newQty=${request.newQty}, newTotalCostBase=${request.newTotalCostBase}",
            )
        }
        val adjustmentCode = resolveAdjustmentCode(request.adjustmentCode)
        ensureAdjustmentCodeUnique(adjustmentCode)
        if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY) {
            periodService.assertPeriodOpen(target.periodKey)
        }

        val batchAdjustCode = "BA-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"
        val reverseQty = -target.qtyDelta
        val reverseCost = InventoryWacCalculator.roundAmount(target.costDeltaBase).negate()
        val repostCost = InventoryWacCalculator.roundAmount(request.newTotalCostBase)
        val repostUnit = InventoryWacCalculator.roundUnitCost(
            repostCost.divide(BigDecimal.valueOf(request.newQty.toLong()), InventoryWacCalculator.UNIT_COST_SCALE, RoundingMode.HALF_UP),
        )
        val netDeltaQty = request.newQty + reverseQty
        val netDeltaCost = InventoryWacCalculator.roundAmount(repostCost.add(reverseCost))
        val docType = request.sourceDocType ?: target.sourceDocType
        val docCode = request.sourceDocCode ?: target.sourceDocCode
        val operatorId = operatorIdOverride ?: currentOperatorId()

        return aggregateLockRegistry.withCodeLock("COST:${target.warehouseCode}:${target.skuCode}") {
            val snapshot = getOrCreateSnapshot(target.warehouseCode, target.skuCode)
            val before = snapshot.toAuditState()

            if (request.mode == CostAdjustmentMode.RETROACTIVE_REPLAY) {
                if (request.dryRun) {
                    val tempRev = buildLedgerEntity(
                        snapshot = snapshot,
                        entryType = CostLedgerEntryType.RED_REVERSAL,
                        sourceDocType = docType,
                        sourceDocCode = docCode,
                        idempotencyKey = "DRY:$adjustmentCode:REV",
                        qtyDelta = reverseQty,
                        costDeltaBase = reverseCost,
                        unitCostApplied = target.unitCostApplied,
                        reversalOfLedgerId = target.id,
                        effectiveTargetSeq = target.ledgerSeq,
                        batchAdjustCode = batchAdjustCode,
                        occurredAt = target.occurredAt,
                        operatorId = operatorId,
                    )
                    val tempPost = buildLedgerEntity(
                        snapshot = snapshot,
                        entryType = CostLedgerEntryType.PURCHASE_INBOUND,
                        sourceDocType = docType,
                        sourceDocCode = docCode,
                        idempotencyKey = "DRY:$adjustmentCode:REP",
                        qtyDelta = request.newQty,
                        costDeltaBase = repostCost,
                        unitCostApplied = repostUnit,
                        effectiveTargetSeq = target.ledgerSeq,
                        batchAdjustCode = batchAdjustCode,
                        occurredAt = target.occurredAt,
                        operatorId = operatorId,
                    )
                    val previewAfter = simulateRetroactiveAfter(snapshot, tempRev, tempPost)
                    return@withCodeLock CostAdjustmentExecutionResponse(
                        dryRun = true,
                        adjustmentCode = adjustmentCode,
                        batchAdjustCode = batchAdjustCode,
                        warehouseCode = target.warehouseCode,
                        skuCode = target.skuCode,
                        adjustmentType = CostAdjustmentType.RED_REVERSAL,
                        adjustmentMode = request.mode,
                        deltaQty = netDeltaQty,
                        deltaCostBase = netDeltaCost,
                        absorbedCostBase = netDeltaCost,
                        before = before.toPreview(),
                        after = previewAfter,
                        newProjectionEpoch = snapshot.projectionEpoch + 1L,
                    )
                }

                val revLedger = appendLedger(
                    snapshot = snapshot,
                    entryType = CostLedgerEntryType.RED_REVERSAL,
                    sourceDocType = docType,
                    sourceDocCode = docCode,
                    idempotencyKey = "ADJ:$adjustmentCode:REV",
                    qtyDelta = reverseQty,
                    costDeltaBase = reverseCost,
                    unitCostApplied = target.unitCostApplied,
                    reversalOfLedgerId = target.id,
                    effectiveTargetSeq = target.ledgerSeq,
                    batchAdjustCode = batchAdjustCode,
                    occurredAt = target.occurredAt,
                    operatorId = operatorId,
                )
                val repostLedger = appendLedger(
                    snapshot = snapshot,
                    entryType = CostLedgerEntryType.PURCHASE_INBOUND,
                    sourceDocType = docType,
                    sourceDocCode = docCode,
                    idempotencyKey = "ADJ:$adjustmentCode:REP",
                    qtyDelta = request.newQty,
                    costDeltaBase = repostCost,
                    unitCostApplied = repostUnit,
                    effectiveTargetSeq = target.ledgerSeq,
                    batchAdjustCode = batchAdjustCode,
                    occurredAt = target.occurredAt,
                    operatorId = operatorId,
                )
                val rebuild = projectionRebuilder.rebuild(
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    dryRun = false,
                    triggeringAdjustmentCode = adjustmentCode,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorIdOverride = operatorId,
                )
                saveAdjustmentRecord(
                    adjustmentCode = adjustmentCode,
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    adjustmentMode = request.mode,
                    allocationStrategy = null,
                    sourceDocType = docType,
                    sourceDocCode = docCode,
                    targetLedgerId = target.id,
                    batchAdjustCode = batchAdjustCode,
                    originalBatchQty = target.qtyDelta,
                    deltaQty = netDeltaQty,
                    deltaCostBase = netDeltaCost,
                    absorbedCostBase = netDeltaCost,
                    varianceCostBase = rebuild.cogsDeltaBase,
                    periodKey = target.periodKey,
                    reasonCode = request.reasonCode,
                    reasonDetail = request.reasonDetail,
                    operatorId = operatorId,
                    auditCode = rebuild.auditCode.orEmpty(),
                )
                recordMetric(CostAdjustmentType.RED_REVERSAL, request.mode)
                publishCostChanged(snapshot, repostLedger)
                return@withCodeLock CostAdjustmentExecutionResponse(
                    dryRun = false,
                    adjustmentCode = adjustmentCode,
                    batchAdjustCode = batchAdjustCode,
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    adjustmentMode = request.mode,
                    deltaQty = netDeltaQty,
                    deltaCostBase = netDeltaCost,
                    absorbedCostBase = netDeltaCost,
                    retroactiveCogsAdjustmentBase = rebuild.cogsDeltaBase,
                    before = before.toPreview(),
                    after = rebuild.after,
                    ledgerId = revLedger.id,
                    repostLedgerId = repostLedger.id,
                    auditCode = rebuild.auditCode,
                    newProjectionEpoch = rebuild.newEpoch,
                )
            }

            // PROSPECTIVE_CURRENT：按净差额更新当前快照（避免中间 0 成本窗口）
            val strategy = CostSnapshotAllocationStrategy.PROPORTIONAL_ON_HAND
            val calc = InventoryWacCalculator.calculateProspectiveAdjustment(
                state = snapshot.toCostState(),
                deltaQty = netDeltaQty,
                deltaCostBase = netDeltaCost,
                strategy = strategy,
                originalBatchQty = target.qtyDelta,
            )
            if (request.dryRun) {
                return@withCodeLock CostAdjustmentExecutionResponse(
                    dryRun = true,
                    adjustmentCode = adjustmentCode,
                    batchAdjustCode = batchAdjustCode,
                    warehouseCode = target.warehouseCode,
                    skuCode = target.skuCode,
                    adjustmentType = CostAdjustmentType.RED_REVERSAL,
                    adjustmentMode = request.mode,
                    allocationStrategy = strategy,
                    deltaQty = netDeltaQty,
                    deltaCostBase = netDeltaCost,
                    absorbedCostBase = calc.absorbedCostBase,
                    soldPortionVarianceBase = calc.soldPortionVarianceBase,
                    negativeFloorVarianceBase = calc.negativeFloorVarianceBase,
                    zeroStockVarianceBase = calc.zeroStockVarianceBase,
                    before = before.toPreview(),
                    after = CostSnapshotPreview(
                        onHandQty = calc.qtyAfter,
                        totalCostBase = calc.totalCostAfter,
                        movingAvgUnitCost = calc.unitCostAfter,
                        snapshotVersion = snapshot.snapshotVersion + 1L,
                        projectionEpoch = snapshot.projectionEpoch,
                    ),
                )
            }
            val now = LocalDateTime.now()
            val revLedger = appendLedger(
                snapshot = snapshot,
                entryType = CostLedgerEntryType.RED_REVERSAL,
                sourceDocType = docType,
                sourceDocCode = docCode,
                idempotencyKey = "ADJ:$adjustmentCode:REV",
                qtyDelta = reverseQty,
                costDeltaBase = reverseCost,
                unitCostApplied = target.unitCostApplied,
                reversalOfLedgerId = target.id,
                batchAdjustCode = batchAdjustCode,
                occurredAt = now,
                operatorId = operatorId,
            )
            val repostLedger = appendLedger(
                snapshot = snapshot,
                entryType = CostLedgerEntryType.PURCHASE_INBOUND,
                sourceDocType = docType,
                sourceDocCode = docCode,
                idempotencyKey = "ADJ:$adjustmentCode:REP",
                qtyDelta = request.newQty,
                costDeltaBase = repostCost,
                unitCostApplied = repostUnit,
                batchAdjustCode = batchAdjustCode,
                occurredAt = now,
                operatorId = operatorId,
            )
            val result = applySnapshotAndAudit(
                adjustmentCode = adjustmentCode,
                batchAdjustCode = batchAdjustCode,
                snapshot = snapshot,
                before = before,
                ledger = repostLedger,
                adjustmentType = CostAdjustmentType.RED_REVERSAL,
                strategy = strategy,
                sourceDocType = docType,
                sourceDocCode = docCode,
                targetLedgerId = target.id,
                originalBatchQty = target.qtyDelta,
                deltaQty = netDeltaQty,
                deltaCostBase = netDeltaCost,
                calc = calc,
                reasonCode = request.reasonCode,
                reasonDetail = request.reasonDetail,
                operatorId = operatorId,
                occurredAt = now,
            )
            result.copy(ledgerId = revLedger.id, repostLedgerId = repostLedger.id)
        }
    }

    fun applyManualRevaluation(
        request: ManualRevaluationRequest,
        operatorIdOverride: String? = null,
    ): CostAdjustmentExecutionResponse {
        val adjustmentCode = resolveAdjustmentCode(request.adjustmentCode)
        ensureAdjustmentCodeUnique(adjustmentCode)

        if (request.targetUnitCost == null && request.targetTotalCostBase == null) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_INVALID,
                "人工重估必须提供 targetUnitCost 或 targetTotalCostBase 之一",
            )
        }

        return aggregateLockRegistry.withCodeLock("COST:${request.warehouseCode}:${request.skuCode}") {
            val snapshot = snapshotRepository.findByWarehouseCodeAndSkuCodeForUpdate(request.warehouseCode, request.skuCode)
                ?: throw BusinessException(
                    BusinessException.COST_SNAPSHOT_NOT_FOUND,
                    "存货成本快照不存在: warehouse=${request.warehouseCode}, sku=${request.skuCode}",
                )
            val before = snapshot.toAuditState()
            val targetTotal = when {
                request.targetTotalCostBase != null -> {
                    if (request.targetTotalCostBase < BigDecimal.ZERO) {
                        throw BusinessException(BusinessException.COST_ADJUSTMENT_INVALID, "目标总成本不能为负")
                    }
                    InventoryWacCalculator.roundAmount(request.targetTotalCostBase)
                }

                else -> {
                    val unit = request.targetUnitCost!!
                    if (unit < BigDecimal.ZERO) {
                        throw BusinessException(BusinessException.COST_ADJUSTMENT_INVALID, "目标单位成本不能为负")
                    }
                    if (snapshot.onHandQty <= 0) {
                        throw BusinessException(BusinessException.COST_ADJUSTMENT_INVALID, "零库存不支持按目标单位成本重估")
                    }
                    InventoryWacCalculator.roundAmount(unit.multiply(BigDecimal.valueOf(snapshot.onHandQty.toLong())))
                }
            }
            val deltaCost = InventoryWacCalculator.roundAmount(targetTotal.subtract(snapshot.totalCostBase))
            if (deltaCost.signum() == 0) {
                throw BusinessException(BusinessException.COST_ADJUSTMENT_INVALID, "目标成本与当前成本一致，无需重估")
            }
            val calc = InventoryWacCalculator.calculateProspectiveAdjustment(
                state = snapshot.toCostState(),
                deltaQty = 0,
                deltaCostBase = deltaCost,
                strategy = CostSnapshotAllocationStrategy.ABSORB_ALL_WITH_FLOOR,
            )
            executeProspective(
                dryRun = request.dryRun,
                adjustmentCode = adjustmentCode,
                snapshot = snapshot,
                before = before,
                adjustmentType = CostAdjustmentType.MANUAL_REVALUATION,
                ledgerEntryType = CostLedgerEntryType.MANUAL_REVALUATION,
                strategy = CostSnapshotAllocationStrategy.ABSORB_ALL_WITH_FLOOR,
                sourceDocType = "MANUAL_REVALUATION",
                sourceDocCode = request.sourceDocCode.ifBlank { adjustmentCode },
                targetLedgerId = null,
                reversalOfLedgerId = null,
                originalBatchQty = null,
                deltaQty = 0,
                deltaCostBase = deltaCost,
                calc = calc,
                reasonCode = request.reasonCode,
                reasonDetail = request.reasonDetail,
                operatorId = operatorIdOverride ?: currentOperatorId(),
            )
        }
    }

    private fun executeProspective(
        dryRun: Boolean,
        adjustmentCode: String,
        snapshot: InventoryCostSnapshot,
        before: InventoryCostAuditService.SnapshotState,
        adjustmentType: CostAdjustmentType,
        ledgerEntryType: CostLedgerEntryType,
        strategy: CostSnapshotAllocationStrategy,
        sourceDocType: String,
        sourceDocCode: String,
        targetLedgerId: Long?,
        reversalOfLedgerId: Long?,
        originalBatchQty: Int?,
        deltaQty: Int,
        deltaCostBase: BigDecimal,
        calc: InventoryWacCalculator.ProspectiveAdjustmentResult,
        reasonCode: String,
        reasonDetail: String,
        operatorId: String,
    ): CostAdjustmentExecutionResponse {
        if (dryRun) {
            return CostAdjustmentExecutionResponse(
                dryRun = true,
                adjustmentCode = adjustmentCode,
                warehouseCode = snapshot.warehouseCode,
                skuCode = snapshot.skuCode,
                adjustmentType = adjustmentType,
                adjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
                allocationStrategy = strategy,
                deltaQty = deltaQty,
                deltaCostBase = deltaCostBase,
                absorbedCostBase = calc.absorbedCostBase,
                soldPortionVarianceBase = calc.soldPortionVarianceBase,
                negativeFloorVarianceBase = calc.negativeFloorVarianceBase,
                zeroStockVarianceBase = calc.zeroStockVarianceBase,
                before = before.toPreview(),
                after = CostSnapshotPreview(
                    onHandQty = calc.qtyAfter,
                    totalCostBase = calc.totalCostAfter,
                    movingAvgUnitCost = calc.unitCostAfter,
                    snapshotVersion = snapshot.snapshotVersion + 1L,
                    projectionEpoch = snapshot.projectionEpoch,
                ),
            )
        }

        val now = LocalDateTime.now()
        val unitApplied = if (deltaQty != 0) {
            InventoryWacCalculator.roundUnitCost(
                calc.absorbedCostBase.abs().divide(
                    BigDecimal.valueOf(kotlin.math.abs(deltaQty).toLong()),
                    InventoryWacCalculator.UNIT_COST_SCALE,
                    RoundingMode.HALF_UP,
                ),
            )
        } else {
            calc.unitCostAfter
        }
        val ledger = appendLedger(
            snapshot = snapshot,
            entryType = ledgerEntryType,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            idempotencyKey = "ADJ:$adjustmentCode",
            qtyDelta = deltaQty,
            costDeltaBase = calc.absorbedCostBase,
            unitCostApplied = unitApplied,
            reversalOfLedgerId = reversalOfLedgerId,
            occurredAt = now,
            operatorId = operatorId,
        )
        return applySnapshotAndAudit(
            adjustmentCode = adjustmentCode,
            batchAdjustCode = null,
            snapshot = snapshot,
            before = before,
            ledger = ledger,
            adjustmentType = adjustmentType,
            strategy = strategy,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            targetLedgerId = targetLedgerId,
            originalBatchQty = originalBatchQty,
            deltaQty = deltaQty,
            deltaCostBase = deltaCostBase,
            calc = calc,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            operatorId = operatorId,
            occurredAt = now,
        )
    }

    private fun applySnapshotAndAudit(
        adjustmentCode: String,
        batchAdjustCode: String?,
        snapshot: InventoryCostSnapshot,
        before: InventoryCostAuditService.SnapshotState,
        ledger: InventoryCostLedger,
        adjustmentType: CostAdjustmentType,
        strategy: CostSnapshotAllocationStrategy,
        sourceDocType: String,
        sourceDocCode: String,
        targetLedgerId: Long?,
        originalBatchQty: Int?,
        deltaQty: Int,
        deltaCostBase: BigDecimal,
        calc: InventoryWacCalculator.ProspectiveAdjustmentResult,
        reasonCode: String,
        reasonDetail: String,
        operatorId: String,
        occurredAt: LocalDateTime,
    ): CostAdjustmentExecutionResponse {
        val nextVersion = snapshot.snapshotVersion + 1L
        snapshot.onHandQty = calc.qtyAfter
        snapshot.totalCostBase = calc.totalCostAfter
        snapshot.movingAvgUnitCost = calc.unitCostAfter
        snapshot.snapshotVersion = nextVersion
        snapshot.lastCostChangeAt = occurredAt
        snapshotRepository.save(snapshot)

        val after = snapshot.toAuditState()
        val audit = auditService.append(
            warehouseCode = snapshot.warehouseCode,
            skuCode = snapshot.skuCode,
            actionType = adjustmentType.name,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            before = before,
            after = after,
            deltaQty = deltaQty,
            deltaCostBase = calc.absorbedCostBase,
            varianceAmountBase = calc.totalVarianceBase,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            ledgerId = ledger.id,
            adjustmentCode = adjustmentCode,
            operatorIdOverride = operatorId,
        )

        priceSnapshotRepository.save(
            InventoryCostPriceSnapshot().apply {
                this.warehouseCode = snapshot.warehouseCode
                this.skuCode = snapshot.skuCode
                this.projectionEpoch = snapshot.projectionEpoch
                this.snapshotVersion = nextVersion
                this.ledgerSeq = ledger.ledgerSeq
                this.ledgerId = ledger.id ?: 0L
                this.effectiveAt = occurredAt
                this.changeType = adjustmentType.name
                this.qtyBefore = before.onHandQty
                this.qtyAfter = after.onHandQty
                this.totalCostBefore = before.totalCostBase
                this.totalCostAfter = after.totalCostBase
                this.unitCostBefore = before.movingAvgUnitCost
                this.unitCostAfter = after.movingAvgUnitCost
                this.isActive = true
                this.adjustmentCode = adjustmentCode
                this.auditCode = audit.auditCode
            },
        )

        val periodKey = occurredAt.format(PERIOD_FORMATTER)
        saveVarianceIfNonZero(
            snapshot, periodKey, CostVarianceType.SOLD_PORTION_VARIANCE, calc.soldPortionVarianceBase,
            sourceDocType, sourceDocCode, ledger.id, adjustmentCode, "按在库留存比例分摊归属已出库部分",
        )
        saveVarianceIfNonZero(
            snapshot, periodKey, CostVarianceType.NEGATIVE_FLOOR_VARIANCE, calc.negativeFloorVarianceBase,
            sourceDocType, sourceDocCode, ledger.id, adjustmentCode, "防负成本触底保护无法吸收缺口",
        )
        saveVarianceIfNonZero(
            snapshot, periodKey, CostVarianceType.ZERO_STOCK_VARIANCE, calc.zeroStockVarianceBase,
            sourceDocType, sourceDocCode, ledger.id, adjustmentCode, "零库存状态下的滞后成本调账",
        )

        saveAdjustmentRecord(
            adjustmentCode = adjustmentCode,
            warehouseCode = snapshot.warehouseCode,
            skuCode = snapshot.skuCode,
            adjustmentType = adjustmentType,
            adjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
            allocationStrategy = strategy,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            targetLedgerId = targetLedgerId,
            batchAdjustCode = batchAdjustCode,
            originalBatchQty = originalBatchQty,
            deltaQty = deltaQty,
            deltaCostBase = deltaCostBase,
            absorbedCostBase = calc.absorbedCostBase,
            varianceCostBase = calc.totalVarianceBase,
            periodKey = periodKey,
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            operatorId = operatorId,
            auditCode = audit.auditCode,
        )

        recordMetric(adjustmentType, CostAdjustmentMode.PROSPECTIVE_CURRENT)
        publishCostChanged(snapshot, ledger)

        return CostAdjustmentExecutionResponse(
            dryRun = false,
            adjustmentCode = adjustmentCode,
            batchAdjustCode = batchAdjustCode,
            warehouseCode = snapshot.warehouseCode,
            skuCode = snapshot.skuCode,
            adjustmentType = adjustmentType,
            adjustmentMode = CostAdjustmentMode.PROSPECTIVE_CURRENT,
            allocationStrategy = strategy,
            deltaQty = deltaQty,
            deltaCostBase = deltaCostBase,
            absorbedCostBase = calc.absorbedCostBase,
            soldPortionVarianceBase = calc.soldPortionVarianceBase,
            negativeFloorVarianceBase = calc.negativeFloorVarianceBase,
            zeroStockVarianceBase = calc.zeroStockVarianceBase,
            before = before.toPreview(),
            after = after.toPreview(),
            ledgerId = ledger.id,
            auditCode = audit.auditCode,
        )
    }

    private fun simulateRetroactiveAfter(
        snapshot: InventoryCostSnapshot,
        vararg extraLedgers: InventoryCostLedger,
    ): CostSnapshotPreview {
        val existing = ledgerRepository.findByWarehouseCodeAndSkuCodeOrderByLedgerSeqAsc(
            snapshot.warehouseCode,
            snapshot.skuCode,
        )
        val combined = (existing + extraLedgers).sortedWith(
            compareBy<InventoryCostLedger>(
                { it.effectiveTargetSeq ?: it.ledgerSeq },
                { if (it.effectiveTargetSeq == null) 0 else 1 },
                { it.ledgerSeq },
            ),
        )
        var state = InventoryWacCalculator.CostState(0, InventoryWacCalculator.ZERO_AMOUNT, InventoryWacCalculator.ZERO_UNIT_COST)
        combined.forEach { l ->
            state = when (l.entryType) {
                CostLedgerEntryType.PURCHASE_INBOUND,
                CostLedgerEntryType.TRANSFER_IN,
                CostLedgerEntryType.RETURN_INBOUND,
                CostLedgerEntryType.STOCK_ADJUST_IN,
                -> {
                    val r = InventoryWacCalculator.applyInbound(state, l.qtyDelta, l.costDeltaBase)
                    InventoryWacCalculator.CostState(r.qtyAfter, r.totalCostAfter, r.unitCostAfter)
                }

                CostLedgerEntryType.SALES_OUTBOUND,
                CostLedgerEntryType.TRANSFER_OUT,
                CostLedgerEntryType.STOCK_ADJUST_OUT,
                -> {
                    val r = InventoryWacCalculator.applyOutbound(state, (-l.qtyDelta).coerceAtLeast(1))
                    InventoryWacCalculator.CostState(r.qtyAfter, r.totalCostAfter, r.unitCostAfter)
                }

                CostLedgerEntryType.PURCHASE_RETURN_OUT -> {
                    val r = InventoryWacCalculator.applyPurchaseReturn(
                        state,
                        (-l.qtyDelta).coerceAtLeast(1),
                        l.originalAmount?.abs() ?: l.costDeltaBase.abs(),
                    )
                    InventoryWacCalculator.CostState(r.qtyAfter, r.totalCostAfter, r.unitCostAfter)
                }

                CostLedgerEntryType.RED_REVERSAL -> {
                    val q1 = (state.qty + l.qtyDelta).coerceAtLeast(0)
                    val c1 = InventoryWacCalculator.roundAmount(state.totalCostBase.add(l.costDeltaBase)).max(BigDecimal.ZERO)
                    val p1 = if (q1 > 0) {
                        InventoryWacCalculator.roundUnitCost(
                            c1.divide(BigDecimal.valueOf(q1.toLong()), InventoryWacCalculator.UNIT_COST_SCALE, RoundingMode.HALF_UP),
                        )
                    } else {
                        state.unitCost
                    }
                    InventoryWacCalculator.CostState(q1, if (q1 == 0) InventoryWacCalculator.ZERO_AMOUNT else c1, p1)
                }

                else -> {
                    val r = InventoryWacCalculator.calculateProspectiveAdjustment(
                        state, l.qtyDelta, l.costDeltaBase, CostSnapshotAllocationStrategy.ABSORB_ALL_WITH_FLOOR,
                    )
                    InventoryWacCalculator.CostState(r.qtyAfter, r.totalCostAfter, r.unitCostAfter)
                }
            }
        }
        return CostSnapshotPreview(
            onHandQty = state.qty,
            totalCostBase = state.totalCostBase,
            movingAvgUnitCost = state.unitCost,
            snapshotVersion = combined.size.toLong(),
            projectionEpoch = snapshot.projectionEpoch + 1L,
        )
    }

    private fun appendLedger(
        snapshot: InventoryCostSnapshot,
        entryType: CostLedgerEntryType,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        qtyDelta: Int,
        costDeltaBase: BigDecimal,
        unitCostApplied: BigDecimal,
        reversalOfLedgerId: Long? = null,
        effectiveTargetSeq: Long? = null,
        batchAdjustCode: String? = null,
        occurredAt: LocalDateTime,
        operatorId: String,
    ): InventoryCostLedger {
        val nextSeq = snapshot.lastLedgerSeq + 1L
        val entity = buildLedgerEntity(
            snapshot = snapshot,
            entryType = entryType,
            sourceDocType = sourceDocType,
            sourceDocCode = sourceDocCode,
            idempotencyKey = idempotencyKey,
            qtyDelta = qtyDelta,
            costDeltaBase = costDeltaBase,
            unitCostApplied = unitCostApplied,
            reversalOfLedgerId = reversalOfLedgerId,
            effectiveTargetSeq = effectiveTargetSeq,
            batchAdjustCode = batchAdjustCode,
            occurredAt = occurredAt,
            operatorId = operatorId,
            ledgerSeq = nextSeq,
        )
        val saved = ledgerRepository.save(entity)
        snapshot.lastLedgerSeq = nextSeq
        snapshotRepository.save(snapshot)
        return saved
    }

    private fun buildLedgerEntity(
        snapshot: InventoryCostSnapshot,
        entryType: CostLedgerEntryType,
        sourceDocType: String,
        sourceDocCode: String,
        idempotencyKey: String,
        qtyDelta: Int,
        costDeltaBase: BigDecimal,
        unitCostApplied: BigDecimal,
        reversalOfLedgerId: Long? = null,
        effectiveTargetSeq: Long? = null,
        batchAdjustCode: String? = null,
        occurredAt: LocalDateTime,
        operatorId: String,
        ledgerSeq: Long = snapshot.lastLedgerSeq + 1L,
    ) = InventoryCostLedger().apply {
        this.ledgerCode = "CL-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
        this.warehouseCode = snapshot.warehouseCode
        this.skuCode = snapshot.skuCode
        this.ledgerSeq = ledgerSeq
        this.periodKey = occurredAt.format(PERIOD_FORMATTER)
        this.idempotencyKey = idempotencyKey
        this.entryType = entryType
        this.sourceDocType = sourceDocType
        this.sourceDocCode = sourceDocCode
        this.reversalOfLedgerId = reversalOfLedgerId
        this.effectiveTargetSeq = effectiveTargetSeq
        this.batchAdjustCode = batchAdjustCode
        this.qtyDelta = qtyDelta
        this.costDeltaBase = InventoryWacCalculator.roundAmount(costDeltaBase)
        this.unitCostApplied = InventoryWacCalculator.roundUnitCost(unitCostApplied)
        this.currencyCode = "CNY"
        this.exchangeRate = InventoryBaseFinanceClient.IDENTITY_RATE
        this.originalAmount = InventoryWacCalculator.roundAmount(costDeltaBase)
        this.occurredAt = occurredAt
        this.createdBy = operatorId
    }

    private fun saveAdjustmentRecord(
        adjustmentCode: String,
        warehouseCode: String,
        skuCode: String,
        adjustmentType: CostAdjustmentType,
        adjustmentMode: CostAdjustmentMode,
        allocationStrategy: CostSnapshotAllocationStrategy?,
        sourceDocType: String,
        sourceDocCode: String,
        targetLedgerId: Long?,
        batchAdjustCode: String?,
        originalBatchQty: Int?,
        deltaQty: Int,
        deltaCostBase: BigDecimal,
        absorbedCostBase: BigDecimal,
        varianceCostBase: BigDecimal,
        periodKey: String,
        reasonCode: String,
        reasonDetail: String,
        operatorId: String,
        auditCode: String,
    ) {
        adjustmentRepository.save(
            InventoryCostAdjustment().apply {
                this.adjustmentCode = adjustmentCode
                this.warehouseCode = warehouseCode
                this.skuCode = skuCode
                this.adjustmentType = adjustmentType
                this.adjustmentMode = adjustmentMode
                this.allocationStrategy = allocationStrategy
                this.sourceDocType = sourceDocType
                this.sourceDocCode = sourceDocCode
                this.targetLedgerId = targetLedgerId
                this.batchAdjustCode = batchAdjustCode
                this.originalBatchQty = originalBatchQty
                this.deltaQty = deltaQty
                this.deltaCostBase = InventoryWacCalculator.roundAmount(deltaCostBase)
                this.absorbedCostBase = InventoryWacCalculator.roundAmount(absorbedCostBase)
                this.varianceCostBase = InventoryWacCalculator.roundAmount(varianceCostBase)
                this.periodKey = periodKey
                this.reasonCode = reasonCode
                this.reasonDetail = reasonDetail.take(500)
                this.operatorId = operatorId
                this.auditCode = auditCode
            },
        )
    }

    private fun saveVarianceIfNonZero(
        snapshot: InventoryCostSnapshot,
        periodKey: String,
        varianceType: CostVarianceType,
        amount: BigDecimal,
        sourceDocType: String,
        sourceDocCode: String,
        ledgerId: Long?,
        adjustmentCode: String,
        remark: String,
    ) {
        val scaled = InventoryWacCalculator.roundAmount(amount)
        if (scaled.signum() == 0) return
        varianceRepository.save(
            CostVarianceEntry().apply {
                this.varianceCode = "CV-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
                this.warehouseCode = snapshot.warehouseCode
                this.skuCode = snapshot.skuCode
                this.periodKey = periodKey
                this.varianceType = varianceType
                this.amountBase = scaled
                this.sourceDocType = sourceDocType
                this.sourceDocCode = sourceDocCode
                this.ledgerId = ledgerId
                this.adjustmentCode = adjustmentCode
                this.remark = remark.take(500)
            },
        )
        meterRegistry?.counter(
            "waves_inventory_cost_variance_amount_base_total",
            "variance_type", varianceType.name,
            "warehouse", snapshot.warehouseCode,
        )?.increment(scaled.abs().toDouble())
    }

    private fun getOrCreateSnapshot(warehouseCode: String, skuCode: String): InventoryCostSnapshot {
        snapshotRepository.findByWarehouseCodeAndSkuCodeForUpdate(warehouseCode, skuCode)?.let { return it }
        return snapshotRepository.save(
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
    }

    private fun ensureAdjustmentCodeUnique(adjustmentCode: String) {
        if (adjustmentRepository.findByAdjustmentCode(adjustmentCode) != null) {
            throw BusinessException(
                BusinessException.COST_ADJUSTMENT_DUPLICATE,
                "成本调整单号已存在: $adjustmentCode",
            )
        }
    }

    private fun resolveAdjustmentCode(requested: String?): String =
        requested?.trim()?.takeIf { it.isNotEmpty() }
            ?: "CADJ-${UUID.randomUUID().toString().replace("-", "").take(12).uppercase()}"

    private fun currentOperatorId(): String =
        AuthContextHolder.get()?.let { it.userCode ?: it.username } ?: "SYSTEM"

    private fun recordMetric(type: CostAdjustmentType, mode: CostAdjustmentMode) {
        meterRegistry?.counter(
            "waves_inventory_cost_adjustment_total",
            "adjustment_type", type.name,
            "mode", mode.name,
        )?.increment()
    }

    private fun publishCostChanged(snapshot: InventoryCostSnapshot, ledger: InventoryCostLedger) {
        val publisher = eventPublisher ?: return
        val event = InventoryCostChanged(
            aggregateId = "${snapshot.warehouseCode}:${snapshot.skuCode}",
            payload = InventoryCostChangedPayload(
                warehouseCode = snapshot.warehouseCode,
                skuCode = snapshot.skuCode,
                ledgerCode = ledger.ledgerCode,
                ledgerSeq = ledger.ledgerSeq,
                entryType = ledger.entryType,
                onHandQtyAfter = snapshot.onHandQty,
                totalCostBaseAfter = snapshot.totalCostBase,
                movingAvgUnitCostAfter = snapshot.movingAvgUnitCost,
                projectionEpoch = snapshot.projectionEpoch,
                snapshotVersion = snapshot.snapshotVersion,
                qtyDelta = ledger.qtyDelta,
                costDeltaBase = ledger.costDeltaBase,
            ),
        )
        if (publisher.isTransactional) {
            publisher.publish(event)
            return
        }
        val publish: () -> Unit = {
            runCatching { publisher.publish(event) }
                .onFailure {
                    log.warn(
                        "发布存货成本调整事件失败 wh={}, sku={}, ledger={}: {}",
                        snapshot.warehouseCode, snapshot.skuCode, ledger.ledgerCode, it.message,
                    )
                }
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    override fun afterCommit() = publish()
                },
            )
        } else {
            publish()
        }
    }

    private fun InventoryCostSnapshot.toCostState() = InventoryWacCalculator.CostState(
        qty = onHandQty,
        totalCostBase = totalCostBase,
        unitCost = movingAvgUnitCost,
    )

    private fun InventoryCostSnapshot.toAuditState() = InventoryCostAuditService.SnapshotState(
        onHandQty = onHandQty,
        totalCostBase = totalCostBase,
        movingAvgUnitCost = movingAvgUnitCost,
        snapshotVersion = snapshotVersion,
        projectionEpoch = projectionEpoch,
    )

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
