package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderResponse
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseAutoOrderService
import cc.miaooo.waves.purchase.service.PurchaseOrderService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/purchase-order")
class PurchaseOrderController(
    private val purchaseOrderService: PurchaseOrderService,
    private val purchaseAutoOrderService: PurchaseAutoOrderService,
) {

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreatePurchaseOrderRequest): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.create(request))
    }

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PostMapping("/from-skus")
    fun createFromSkus(
        @Valid @RequestBody request: CreatePurchaseOrdersFromSkusRequest,
    ): ResponseDto<CreatePurchaseOrdersFromSkusResponse> =
        ResponseDto.success(purchaseAutoOrderService.createFromSkus(request))

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<StatusStatsResponse> {
        return ResponseDto.success(purchaseOrderService.stats())
    }

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PutMapping("/code/{purchaseOrderCode}")
    fun updateByCode(
        @PathVariable purchaseOrderCode: String,
        @Valid @RequestBody request: UpdatePurchaseOrderRequest
    ): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.updateByCode(purchaseOrderCode, request))
    }

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping("/code/{purchaseOrderCode}")
    fun getByCode(@PathVariable purchaseOrderCode: String): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.getByCode(purchaseOrderCode))
    }

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(name = "status", required = false) statuses: List<PurchaseOrderStatus>?,
    ): ResponseDto<PageResponse<PurchaseOrderResponse>> {
        return ResponseDto.success(purchaseOrderService.list(PageRequest.of(page, size), statuses))
    }

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PutMapping("/code/{purchaseOrderCode}/submit")
    fun submit(@PathVariable purchaseOrderCode: String): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.submit(purchaseOrderCode))
    }

    @RequirePermission(PurchasePermission.ORDER_CONFIRM)
    @PutMapping("/code/{purchaseOrderCode}/confirm")
    fun confirm(@PathVariable purchaseOrderCode: String): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.confirm(purchaseOrderCode))
    }

    @RequirePermission(PurchasePermission.ORDER_CONFIRM)
    @PutMapping("/code/{purchaseOrderCode}/ship")
    fun ship(@PathVariable purchaseOrderCode: String): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.ship(purchaseOrderCode))
    }

    @RequirePermission(PurchasePermission.ORDER_CANCEL)
    @PutMapping("/code/{purchaseOrderCode}/cancel")
    fun cancel(@PathVariable purchaseOrderCode: String): ResponseDto<PurchaseOrderResponse> {
        return ResponseDto.success(purchaseOrderService.cancel(purchaseOrderCode))
    }
}
