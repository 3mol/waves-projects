package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.inventory.dto.BlueCostAdjustmentRequest
import cc.miaooo.waves.inventory.dto.CostAdjustmentExecutionResponse
import cc.miaooo.waves.inventory.dto.ManualRevaluationRequest
import cc.miaooo.waves.inventory.dto.ProjectionRebuildResponse
import cc.miaooo.waves.inventory.dto.RebuildProjectionRequest
import cc.miaooo.waves.inventory.dto.RedReversalRequest
import cc.miaooo.waves.inventory.dto.RedReverseAndRepostRequest
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.InventoryCostAdjustmentService
import cc.miaooo.waves.inventory.service.InventoryCostProjectionRebuilder
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/inventory/cost")
class InventoryCostAdjustmentController(
    private val adjustmentService: InventoryCostAdjustmentService,
    private val projectionRebuilder: InventoryCostProjectionRebuilder,
) {

    @RequirePermission(InventoryPermission.COST_ADJUST)
    @PostMapping("/adjustments/red-reversal")
    fun redReversal(
        @Valid @RequestBody request: RedReversalRequest,
    ): ResponseDto<CostAdjustmentExecutionResponse> =
        ResponseDto.success(adjustmentService.applyRedReversal(request))

    @RequirePermission(InventoryPermission.COST_ADJUST)
    @PostMapping("/adjustments/blue-adjustment")
    fun blueAdjustment(
        @Valid @RequestBody request: BlueCostAdjustmentRequest,
    ): ResponseDto<CostAdjustmentExecutionResponse> =
        ResponseDto.success(adjustmentService.applyBlueAdjustment(request))

    @RequirePermission(InventoryPermission.COST_ADJUST)
    @PostMapping("/adjustments/red-reverse-and-repost")
    fun redReverseAndRepost(
        @Valid @RequestBody request: RedReverseAndRepostRequest,
    ): ResponseDto<CostAdjustmentExecutionResponse> =
        ResponseDto.success(adjustmentService.applyRedReverseAndRepost(request))

    @RequirePermission(InventoryPermission.COST_ADJUST)
    @PostMapping("/adjustments/manual-revaluation")
    fun manualRevaluation(
        @Valid @RequestBody request: ManualRevaluationRequest,
    ): ResponseDto<CostAdjustmentExecutionResponse> =
        ResponseDto.success(adjustmentService.applyManualRevaluation(request))

    @RequirePermission(InventoryPermission.COST_RECALCULATE)
    @PostMapping("/projections/rebuild")
    fun rebuildProjection(
        @Valid @RequestBody request: RebuildProjectionRequest,
    ): ResponseDto<ProjectionRebuildResponse> =
        ResponseDto.success(
            projectionRebuilder.rebuild(
                warehouseCode = request.warehouseCode,
                skuCode = request.skuCode,
                dryRun = request.dryRun,
                reasonCode = request.reasonCode,
                reasonDetail = request.reasonDetail,
            ),
        )
}
