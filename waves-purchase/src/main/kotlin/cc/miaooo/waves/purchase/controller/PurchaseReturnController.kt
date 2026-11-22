package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.service.PurchaseReturnService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/purchase-return")
class PurchaseReturnController(private val purchaseReturnService: PurchaseReturnService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreatePurchaseReturnRequest): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.create(request))
    }

    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(purchaseReturnService.stats())
    }

    @GetMapping("/code/{returnCode}")
    fun getByCode(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.getByCode(returnCode))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<PurchaseReturnStatus>?,
    ): ResponseDto<PageResponse<PurchaseReturnResponse>> {
        return ResponseDto.success(purchaseReturnService.list(PageRequest.of(page, size), statuses))
    }

    @PutMapping("/code/{returnCode}/submit")
    fun submit(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.submit(returnCode))
    }

    @PutMapping("/code/{returnCode}/confirm")
    fun confirm(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.confirm(returnCode))
    }
}
