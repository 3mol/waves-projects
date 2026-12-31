package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostVarianceType
import cc.miaooo.waves.inventory.dto.CostVarianceEntryResponse
import cc.miaooo.waves.inventory.dto.InventoryCostAdjustmentResponse
import cc.miaooo.waves.inventory.dto.InventoryCostLedgerResponse
import cc.miaooo.waves.inventory.dto.InventoryCostPriceSnapshotResponse
import cc.miaooo.waves.inventory.dto.InventoryCostSnapshotResponse
import cc.miaooo.waves.inventory.dto.PriceSnapshotDiffResponse
import cc.miaooo.waves.inventory.dto.TransferInTransitCostResponse
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.InventoryCostQueryService
import org.springframework.data.domain.PageRequest
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.LocalDateTime

@RestController
@RequestMapping("/api/inventory/cost")
class InventoryCostQueryController(
    private val queryService: InventoryCostQueryService,
) {

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/snapshots")
    fun listSnapshots(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryCostSnapshotResponse>> =
        ResponseDto.success(queryService.listSnapshots(warehouseCode, skuCode, PageRequest.of(page, size)))

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/snapshots/{warehouseCode}/{skuCode}")
    fun getSnapshot(
        @PathVariable warehouseCode: String,
        @PathVariable skuCode: String,
    ): ResponseDto<InventoryCostSnapshotResponse> =
        ResponseDto.success(queryService.getSnapshot(warehouseCode, skuCode))

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/ledgers")
    fun listLedgers(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) periodKey: String?,
        @RequestParam(required = false) sourceDocCode: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryCostLedgerResponse>> =
        ResponseDto.success(
            queryService.listLedgers(warehouseCode, skuCode, periodKey, sourceDocCode, PageRequest.of(page, size)),
        )

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/variances")
    fun listVariances(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) periodKey: String?,
        @RequestParam(required = false) varianceType: CostVarianceType?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<CostVarianceEntryResponse>> =
        ResponseDto.success(
            queryService.listVariances(warehouseCode, skuCode, periodKey, varianceType, PageRequest.of(page, size)),
        )

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/in-transit")
    fun listInTransit(
        @RequestParam(required = false) shipmentCode: String?,
        @RequestParam(required = false) transferOrderCode: String?,
        @RequestParam(required = false) toWarehouseCode: String?,
        @RequestParam(required = false) status: TransferTransitCostStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<TransferInTransitCostResponse>> =
        ResponseDto.success(
            queryService.listInTransit(shipmentCode, transferOrderCode, toWarehouseCode, status, PageRequest.of(page, size)),
        )

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/price-snapshots")
    fun listPriceSnapshots(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) projectionEpoch: Long?,
        @RequestParam(defaultValue = "false") activeOnly: Boolean,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryCostPriceSnapshotResponse>> =
        ResponseDto.success(
            queryService.listPriceSnapshots(warehouseCode, skuCode, projectionEpoch, activeOnly, PageRequest.of(page, size)),
        )

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/price-snapshots/as-of")
    fun getPriceSnapshotAsOf(
        @RequestParam warehouseCode: String,
        @RequestParam skuCode: String,
        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) asOf: LocalDateTime,
    ): ResponseDto<InventoryCostPriceSnapshotResponse> =
        ResponseDto.success(queryService.getPriceSnapshotAsOf(warehouseCode, skuCode, asOf))

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/price-snapshots/diff")
    fun diffPriceSnapshots(
        @RequestParam warehouseCode: String,
        @RequestParam skuCode: String,
        @RequestParam fromEpoch: Long,
        @RequestParam toEpoch: Long,
    ): ResponseDto<PriceSnapshotDiffResponse> =
        ResponseDto.success(queryService.diffPriceSnapshots(warehouseCode, skuCode, fromEpoch, toEpoch))

    @RequirePermission(InventoryPermission.COST_READ)
    @GetMapping("/adjustments")
    fun listAdjustments(
        @RequestParam(required = false) warehouseCode: String?,
        @RequestParam(required = false) skuCode: String?,
        @RequestParam(required = false) adjustmentType: CostAdjustmentType?,
        @RequestParam(required = false) periodKey: String?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<InventoryCostAdjustmentResponse>> =
        ResponseDto.success(
            queryService.listAdjustments(warehouseCode, skuCode, adjustmentType, periodKey, PageRequest.of(page, size)),
        )
}
