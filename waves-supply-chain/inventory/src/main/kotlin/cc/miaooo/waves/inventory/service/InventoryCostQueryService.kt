package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CostVarianceEntryResponse
import cc.miaooo.waves.inventory.dto.InventoryCostAdjustmentResponse
import cc.miaooo.waves.inventory.dto.InventoryCostLedgerResponse
import cc.miaooo.waves.inventory.dto.InventoryCostPriceSnapshotResponse
import cc.miaooo.waves.inventory.dto.InventoryCostSnapshotResponse
import cc.miaooo.waves.inventory.dto.PriceSnapshotDiffResponse
import cc.miaooo.waves.inventory.dto.TransferInTransitCostResponse
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostAdjustment
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InventoryCostAdjustmentRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.TransferInTransitCostRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

/**
 * Read Side：存货成本实时快照、不可变凭证流、价格快照时间线、差异台账与调拨在途成本只读查询服务。
 */
@Service
@Transactional(readOnly = true)
class InventoryCostQueryService @Autowired constructor(
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val varianceRepository: CostVarianceEntryRepository,
    private val transitCostRepository: TransferInTransitCostRepository,
    private val priceSnapshotRepository: InventoryCostPriceSnapshotRepository,
    private val adjustmentRepository: InventoryCostAdjustmentRepository? = null,
) {

    fun listSnapshots(
        warehouseCode: String?,
        skuCode: String?,
        pageable: Pageable,
    ): PageResponse<InventoryCostSnapshotResponse> =
        snapshotRepository.search(warehouseCode, skuCode, pageable).toResponse { it.toResponse() }

    fun getSnapshot(warehouseCode: String, skuCode: String): InventoryCostSnapshotResponse {
        val snapshot = snapshotRepository.findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)
            ?: throw BusinessException(
                BusinessException.COST_SNAPSHOT_NOT_FOUND,
                "存货成本快照不存在: warehouse=$warehouseCode, sku=$skuCode",
            )
        return snapshot.toResponse()
    }

    fun listLedgers(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        sourceDocCode: String?,
        pageable: Pageable,
    ): PageResponse<InventoryCostLedgerResponse> =
        ledgerRepository.search(warehouseCode, skuCode, periodKey, sourceDocCode, pageable)
            .toResponse { it.toResponse() }

    fun listVariances(
        warehouseCode: String?,
        skuCode: String?,
        periodKey: String?,
        varianceType: CostVarianceType?,
        pageable: Pageable,
    ): PageResponse<CostVarianceEntryResponse> =
        varianceRepository.search(warehouseCode, skuCode, periodKey, varianceType, pageable)
            .toResponse { it.toResponse() }

    fun listInTransit(
        shipmentCode: String?,
        transferOrderCode: String?,
        toWarehouseCode: String?,
        status: TransferTransitCostStatus?,
        pageable: Pageable,
    ): PageResponse<TransferInTransitCostResponse> =
        transitCostRepository.search(shipmentCode, transferOrderCode, toWarehouseCode, status, pageable)
            .toResponse { it.toResponse() }

    fun listPriceSnapshots(
        warehouseCode: String?,
        skuCode: String?,
        projectionEpoch: Long?,
        activeOnly: Boolean,
        pageable: Pageable,
    ): PageResponse<InventoryCostPriceSnapshotResponse> =
        priceSnapshotRepository.search(warehouseCode, skuCode, projectionEpoch, activeOnly, pageable)
            .toResponse { it.toResponse() }

    fun getPriceSnapshotAsOf(
        warehouseCode: String,
        skuCode: String,
        asOf: LocalDateTime,
    ): InventoryCostPriceSnapshotResponse {
        val snap = priceSnapshotRepository.findActiveAsOf(warehouseCode, skuCode, asOf)
            ?: throw BusinessException(
                BusinessException.COST_SNAPSHOT_NOT_FOUND,
                "指定时点无有效价格快照: warehouse=$warehouseCode, sku=$skuCode, asOf=$asOf",
            )
        return snap.toResponse()
    }

    fun diffPriceSnapshots(
        warehouseCode: String,
        skuCode: String,
        fromEpoch: Long,
        toEpoch: Long,
    ): PriceSnapshotDiffResponse {
        val fromList = priceSnapshotRepository
            .findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(warehouseCode, skuCode, fromEpoch)
            .map { it.toResponse() }
        val toList = priceSnapshotRepository
            .findByWarehouseCodeAndSkuCodeAndProjectionEpochOrderBySnapshotVersionAsc(warehouseCode, skuCode, toEpoch)
            .map { it.toResponse() }
        val fromFinalUnit = fromList.lastOrNull()?.unitCostAfter
        val toFinalUnit = toList.lastOrNull()?.unitCostAfter
        val fromFinalTotal = fromList.lastOrNull()?.totalCostAfter
        val toFinalTotal = toList.lastOrNull()?.totalCostAfter
        return PriceSnapshotDiffResponse(
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            fromEpoch = fromEpoch,
            toEpoch = toEpoch,
            fromSnapshots = fromList,
            toSnapshots = toList,
            fromFinalUnitCost = fromFinalUnit,
            toFinalUnitCost = toFinalUnit,
            unitCostDiff = if (fromFinalUnit != null && toFinalUnit != null) {
                InventoryWacCalculator.roundUnitCost(toFinalUnit.subtract(fromFinalUnit))
            } else {
                null
            },
            fromFinalTotalCost = fromFinalTotal,
            toFinalTotalCost = toFinalTotal,
            totalCostDiff = if (fromFinalTotal != null && toFinalTotal != null) {
                InventoryWacCalculator.roundAmount(toFinalTotal.subtract(fromFinalTotal))
            } else {
                null
            },
        )
    }

    fun listAdjustments(
        warehouseCode: String?,
        skuCode: String?,
        adjustmentType: CostAdjustmentType?,
        periodKey: String?,
        pageable: Pageable,
    ): PageResponse<InventoryCostAdjustmentResponse> {
        val repo = adjustmentRepository ?: return PageResponse(emptyList(), 0L, pageable.pageNumber, pageable.pageSize)
        return repo.search(warehouseCode, skuCode, adjustmentType, periodKey, pageable)
            .toResponse { it.toResponse() }
    }

    private fun InventoryCostSnapshot.toResponse() = InventoryCostSnapshotResponse(
        id = id,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        onHandQty = onHandQty,
        totalCostBase = totalCostBase,
        movingAvgUnitCost = movingAvgUnitCost,
        lastLedgerSeq = lastLedgerSeq,
        snapshotVersion = snapshotVersion,
        projectionEpoch = projectionEpoch,
        lastCostChangeAt = lastCostChangeAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun InventoryCostLedger.toResponse() = InventoryCostLedgerResponse(
        id = id,
        ledgerCode = ledgerCode,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        ledgerSeq = ledgerSeq,
        periodKey = periodKey,
        idempotencyKey = idempotencyKey,
        entryType = entryType,
        sourceDocType = sourceDocType,
        sourceDocCode = sourceDocCode,
        reversalOfLedgerId = reversalOfLedgerId,
        effectiveTargetSeq = effectiveTargetSeq,
        batchAdjustCode = batchAdjustCode,
        qtyDelta = qtyDelta,
        costDeltaBase = costDeltaBase,
        unitCostApplied = unitCostApplied,
        currencyCode = currencyCode,
        exchangeRate = exchangeRate,
        originalAmount = originalAmount,
        occurredAt = occurredAt,
        createdBy = createdBy,
    )

    private fun CostVarianceEntry.toResponse() = CostVarianceEntryResponse(
        id = id,
        varianceCode = varianceCode,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        periodKey = periodKey,
        varianceType = varianceType,
        amountBase = amountBase,
        sourceDocType = sourceDocType,
        sourceDocCode = sourceDocCode,
        ledgerId = ledgerId,
        adjustmentCode = adjustmentCode,
        remark = remark,
        createdAt = createdAt,
    )

    private fun TransferInTransitCost.toResponse() = TransferInTransitCostResponse(
        id = id,
        shipmentCode = shipmentCode,
        transferOrderCode = transferOrderCode,
        fromWarehouseCode = fromWarehouseCode,
        toWarehouseCode = toWarehouseCode,
        skuCode = skuCode,
        quantity = quantity,
        goodsCostBase = goodsCostBase,
        allocatedFreightBase = allocatedFreightBase,
        status = status,
        outboundOrderCode = outboundOrderCode,
        inboundOrderCode = inboundOrderCode,
        capitalizedAt = capitalizedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun InventoryCostPriceSnapshot.toResponse() = InventoryCostPriceSnapshotResponse(
        id = id,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        projectionEpoch = projectionEpoch,
        snapshotVersion = snapshotVersion,
        ledgerSeq = ledgerSeq,
        ledgerId = ledgerId,
        effectiveAt = effectiveAt,
        changeType = changeType,
        qtyBefore = qtyBefore,
        qtyAfter = qtyAfter,
        totalCostBefore = totalCostBefore,
        totalCostAfter = totalCostAfter,
        unitCostBefore = unitCostBefore,
        unitCostAfter = unitCostAfter,
        isActive = isActive,
        supersededByEpoch = supersededByEpoch,
        adjustmentCode = adjustmentCode,
        auditCode = auditCode,
    )

    private fun InventoryCostAdjustment.toResponse() = InventoryCostAdjustmentResponse(
        id = id,
        adjustmentCode = adjustmentCode,
        warehouseCode = warehouseCode,
        skuCode = skuCode,
        adjustmentType = adjustmentType,
        adjustmentMode = adjustmentMode,
        allocationStrategy = allocationStrategy,
        sourceDocType = sourceDocType,
        sourceDocCode = sourceDocCode,
        targetLedgerId = targetLedgerId,
        batchAdjustCode = batchAdjustCode,
        originalBatchQty = originalBatchQty,
        deltaQty = deltaQty,
        deltaCostBase = deltaCostBase,
        absorbedCostBase = absorbedCostBase,
        varianceCostBase = varianceCostBase,
        periodKey = periodKey,
        reasonCode = reasonCode,
        reasonDetail = reasonDetail,
        operatorId = operatorId,
        auditCode = auditCode,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
