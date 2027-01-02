package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.AddSkusToDraftPoolRequest
import cc.miaooo.waves.purchase.dto.AddSkusToDraftPoolResponse
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftRequest
import cc.miaooo.waves.purchase.dto.ConfirmPurchaseDraftResponse
import cc.miaooo.waves.purchase.dto.DiscardPurchaseDraftRequest
import cc.miaooo.waves.purchase.dto.PurchaseDraftConfirmPreviewResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolResponse
import cc.miaooo.waves.purchase.dto.PurchaseDraftPoolStatsResponse
import cc.miaooo.waves.purchase.dto.UpdateDraftPoolItemQuantityRequest
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.PurchaseDraftPoolService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/purchase-order/draft-pool")
class PurchaseDraftPoolController(
    private val draftPoolService: PurchaseDraftPoolService,
) {

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping
    fun list(
        @RequestParam(required = false) status: PurchaseDraftPoolStatus? = null,
        @RequestParam(required = false) supplierCode: String? = null,
        @RequestParam(required = false) keyword: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<PurchaseDraftPoolResponse>> = ResponseDto.success(
        draftPoolService.search(status, supplierCode, keyword, PageRequest.of(page, size.coerceIn(1, 100))),
    )

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping("/stats")
    fun stats(): ResponseDto<PurchaseDraftPoolStatsResponse> =
        ResponseDto.success(draftPoolService.stats())

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping("/{draftCode}")
    fun getByCode(@PathVariable draftCode: String): ResponseDto<PurchaseDraftPoolResponse> =
        ResponseDto.success(draftPoolService.getByDraftCode(draftCode))

    @RequirePermission(PurchasePermission.ORDER_READ)
    @GetMapping("/{draftCode}/confirm-preview")
    fun confirmPreview(
        @PathVariable draftCode: String,
        @RequestParam(defaultValue = "true") respectMoq: Boolean = true,
    ): ResponseDto<PurchaseDraftConfirmPreviewResponse> =
        ResponseDto.success(draftPoolService.confirmPreview(draftCode, respectMoq))

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PostMapping("/add-skus")
    fun addSkus(
        @Valid @RequestBody request: AddSkusToDraftPoolRequest,
    ): ResponseDto<AddSkusToDraftPoolResponse> =
        ResponseDto.success(draftPoolService.addSkusToPool(request))

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PutMapping("/{draftCode}/items/{skuCode}")
    fun updateItemQuantity(
        @PathVariable draftCode: String,
        @PathVariable skuCode: String,
        @Valid @RequestBody request: UpdateDraftPoolItemQuantityRequest,
    ): ResponseDto<PurchaseDraftPoolResponse> =
        ResponseDto.success(draftPoolService.updateItemQuantity(draftCode, skuCode, request.plannedQuantity))

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @DeleteMapping("/{draftCode}/items/{skuCode}")
    fun removeItem(
        @PathVariable draftCode: String,
        @PathVariable skuCode: String,
    ): ResponseDto<PurchaseDraftPoolResponse> =
        ResponseDto.success(draftPoolService.removeItem(draftCode, skuCode))

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PostMapping("/{draftCode}/confirm")
    fun confirm(
        @PathVariable draftCode: String,
        @Valid @RequestBody request: ConfirmPurchaseDraftRequest,
    ): ResponseDto<ConfirmPurchaseDraftResponse> =
        ResponseDto.success(draftPoolService.confirmToPurchaseOrder(draftCode, request))

    @RequirePermission(PurchasePermission.ORDER_WRITE)
    @PutMapping("/{draftCode}/discard")
    fun discard(
        @PathVariable draftCode: String,
        @RequestBody(required = false) request: DiscardPurchaseDraftRequest? = null,
    ): ResponseDto<PurchaseDraftPoolResponse> =
        ResponseDto.success(draftPoolService.discard(draftCode, request?.remark.orEmpty()))
}
