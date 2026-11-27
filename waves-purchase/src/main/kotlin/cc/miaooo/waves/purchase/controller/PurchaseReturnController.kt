package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseReturnService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/purchase-return")
class PurchaseReturnController(private val purchaseReturnService: PurchaseReturnService) {

    @RequirePermission(PurchasePermission.RETURN_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreatePurchaseReturnRequest): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.create(request))
    }

    @RequirePermission(PurchasePermission.RETURN_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(purchaseReturnService.stats())
    }

    @RequirePermission(PurchasePermission.RETURN_READ)
    @GetMapping("/code/{returnCode}")
    fun getByCode(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.getByCode(returnCode))
    }

    @RequirePermission(PurchasePermission.RETURN_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<PurchaseReturnStatus>?,
    ): ResponseDto<PageResponse<PurchaseReturnResponse>> {
        return ResponseDto.success(purchaseReturnService.list(PageRequest.of(page, size), statuses))
    }

    @RequirePermission(PurchasePermission.RETURN_WRITE)
    @PutMapping("/code/{returnCode}/submit")
    fun submit(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.submit(returnCode))
    }

    @RequirePermission(PurchasePermission.RETURN_CONFIRM)
    @PutMapping("/code/{returnCode}/confirm")
    fun confirm(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.confirm(returnCode))
    }
}
