package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.service.PurchaseReturnService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/purchase-return")
class PurchaseReturnController(private val purchaseReturnService: PurchaseReturnService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreatePurchaseReturnRequest): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.create(request))
    }

    @GetMapping("/code/{returnCode}")
    fun getByCode(@PathVariable returnCode: String): ResponseDto<PurchaseReturnResponse> {
        return ResponseDto.success(purchaseReturnService.getByCode(returnCode))
    }

    @GetMapping
    fun list(): ResponseDto<List<PurchaseReturnResponse>> {
        return ResponseDto.success(purchaseReturnService.list())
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
