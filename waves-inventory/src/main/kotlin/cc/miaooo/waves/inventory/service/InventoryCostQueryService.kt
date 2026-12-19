package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CostVarianceEntryResponse
import cc.miaooo.waves.inventory.dto.InventoryCostLedgerResponse
import cc.miaooo.waves.inventory.dto.InventoryCostPriceSnapshotResponse
import cc.miaooo.waves.inventory.dto.InventoryCostSnapshotResponse
import cc.miaooo.waves.inventory.dto.TransferInTransitCostResponse
import cc.miaooo.waves.inventory.entity.CostVarianceEntry
import cc.miaooo.waves.inventory.entity.InventoryCostLedger
import cc.miaooo.waves.inventory.entity.InventoryCostPriceSnapshot
import cc.miaooo.waves.inventory.entity.InventoryCostSnapshot
import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.CostVarianceEntryRepository
import cc.miaooo.waves.inventory.repository.InventoryCostLedgerRepository
import cc.miaooo.waves.inventory.repository.InventoryCostPriceSnapshotRepository
import cc.miaooo.waves.inventory.repository.InventoryCostSnapshotRepository
import cc.miaooo.waves.inventory.repository.TransferInTransitCostRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Read Side：存货成本实时快照、不可变凭证流、价格快照时间线、差异台账与调拨在途成本只读查询服务。
 */
@Service
@Transactional(readOnly = true)
class InventoryCostQueryService(
    private val snapshotRepository: InventoryCostSnapshotRepository,
    private val ledgerRepository: InventoryCostLedgerRepository,
    private val varianceRepository: CostVarianceEntryRepository,
    private val transitCostRepository: TransferInTransitCostRepository,
    private val priceSnapshotRepository: InventoryCostPriceSnapshotRepository,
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
}
