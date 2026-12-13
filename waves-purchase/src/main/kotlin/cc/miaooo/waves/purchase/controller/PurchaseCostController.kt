package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.purchase.dto.CreatePurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.CreatePurchasePriceAdjustmentRequest
import cc.miaooo.waves.purchase.dto.PreviewPurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeAllocationPreviewResponse
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeResponse
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentResponse
import cc.miaooo.waves.purchase.dto.ReversePurchaseCostChargeRequest
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseCostChargeService
import cc.miaooo.waves.purchase.service.PurchasePriceAdjustmentService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 采购成本接口（阶段 3 第 3 站）：附加费用归集 / 分摊 / 红冲与事后价差调账。
 *
 * 职责分离：查看成本（COST_READ）、录入与分摊（COST_WRITE）、过账与红冲（COST_ADJUST）三组权限相互独立。
 */
@RestController
@RequestMapping("/api/purchase-cost")
class PurchaseCostController(
    private val chargeService: PurchaseCostChargeService,
    private val adjustmentService: PurchasePriceAdjustmentService,
) {

    // ============================== 采购附加费用 ==============================

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/charges")
    fun listCharges(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "purchaseOrderCode", required = false) purchaseOrderCode: String?,
        @RequestParam(name = "status", required = false) status: PurchaseCostChargeStatus?,
    ): ResponseDto<PageResponse<PurchaseCostChargeResponse>> =
        ResponseDto.success(chargeService.list(PageRequest.of(page, size), purchaseOrderCode, status))

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/charges/stats")
    fun chargeStats(): ResponseDto<StatusStatsResponse> = ResponseDto.success(chargeService.stats())

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/charges/code/{chargeCode}")
    fun getCharge(@PathVariable chargeCode: String): ResponseDto<PurchaseCostChargeResponse> =
        ResponseDto.success(chargeService.getByCode(chargeCode))

    @RequirePermission(PurchasePermission.COST_READ)
    @PostMapping("/charges/preview")
    fun previewAllocation(
        @Valid @RequestBody request: PreviewPurchaseCostChargeRequest,
    ): ResponseDto<PurchaseCostChargeAllocationPreviewResponse> =
        ResponseDto.success(chargeService.previewAllocation(request))

    @RequirePermission(PurchasePermission.COST_WRITE)
    @PostMapping("/charges")
    fun createCharge(
        @Valid @RequestBody request: CreatePurchaseCostChargeRequest,
    ): ResponseDto<PurchaseCostChargeResponse> = ResponseDto.success(chargeService.create(request))

    @RequirePermission(PurchasePermission.COST_ADJUST)
    @PostMapping("/charges/code/{chargeCode}/post")
    fun postCharge(@PathVariable chargeCode: String): ResponseDto<PurchaseCostChargeResponse> =
        ResponseDto.success(chargeService.post(chargeCode))

    /** 请求体允许缺省：红冲原因必填由服务层统一判定（返回 4020），避免缺 body 时落入兜底的 500。 */
    @RequirePermission(PurchasePermission.COST_ADJUST)
    @PostMapping("/charges/code/{chargeCode}/reverse")
    fun reverseCharge(
        @PathVariable chargeCode: String,
        @Valid @RequestBody(required = false) request: ReversePurchaseCostChargeRequest?,
    ): ResponseDto<PurchaseCostChargeResponse> =
        ResponseDto.success(chargeService.reverse(chargeCode, request?.reason ?: ""))

    // ============================== 采购事后价差调账 ==============================

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/adjustments")
    fun listAdjustments(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "purchaseOrderCode", required = false) purchaseOrderCode: String?,
        @RequestParam(name = "receiveOrderCode", required = false) receiveOrderCode: String?,
        @RequestParam(name = "status", required = false) status: PurchasePriceAdjustmentStatus?,
    ): ResponseDto<PageResponse<PurchasePriceAdjustmentResponse>> = ResponseDto.success(
        adjustmentService.list(PageRequest.of(page, size), purchaseOrderCode, receiveOrderCode, status),
    )

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/adjustments/stats")
    fun adjustmentStats(): ResponseDto<StatusStatsResponse> = ResponseDto.success(adjustmentService.stats())

    @RequirePermission(PurchasePermission.COST_READ)
    @GetMapping("/adjustments/code/{adjustmentCode}")
    fun getAdjustment(@PathVariable adjustmentCode: String): ResponseDto<PurchasePriceAdjustmentResponse> =
        ResponseDto.success(adjustmentService.getByCode(adjustmentCode))

    @RequirePermission(PurchasePermission.COST_WRITE)
    @PostMapping("/adjustments")
    fun createAdjustment(
        @Valid @RequestBody request: CreatePurchasePriceAdjustmentRequest,
    ): ResponseDto<PurchasePriceAdjustmentResponse> = ResponseDto.success(adjustmentService.create(request))

    @RequirePermission(PurchasePermission.COST_ADJUST)
    @PostMapping("/adjustments/code/{adjustmentCode}/post")
    fun postAdjustment(@PathVariable adjustmentCode: String): ResponseDto<PurchasePriceAdjustmentResponse> =
        ResponseDto.success(adjustmentService.post(adjustmentCode))

    @RequirePermission(PurchasePermission.COST_WRITE)
    @PostMapping("/adjustments/code/{adjustmentCode}/cancel")
    fun cancelAdjustment(@PathVariable adjustmentCode: String): ResponseDto<PurchasePriceAdjustmentResponse> =
        ResponseDto.success(adjustmentService.cancel(adjustmentCode))
}
