package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.security.LogicalMode
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchRequest
import cc.miaooo.waves.purchase.dto.SkuQuoteBatchResponse
import cc.miaooo.waves.purchase.dto.SkuSupplierResponse
import cc.miaooo.waves.purchase.dto.UpsertSkuSupplierRequest
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.SkuSupplierService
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
@RequestMapping("/api/supplier/sku-bindings")
class SkuSupplierController(
    private val skuSupplierService: SkuSupplierService,
) {

    @RequirePermission(PurchasePermission.SUPPLIER_READ)
    @GetMapping
    fun search(
        @RequestParam(required = false) skuCode: String? = null,
        @RequestParam(required = false) supplierCode: String? = null,
        @RequestParam(required = false) keyword: String? = null,
        @RequestParam(defaultValue = "0") page: Int = 0,
        @RequestParam(defaultValue = "20") size: Int = 20,
    ): ResponseDto<PageResponse<SkuSupplierResponse>> = ResponseDto.success(
        skuSupplierService.search(skuCode, supplierCode, keyword, PageRequest.of(page, size.coerceIn(1, 100))),
    )

    @RequirePermission(PurchasePermission.SUPPLIER_READ, PurchasePermission.ORDER_READ, logical = LogicalMode.ANY)
    @GetMapping("/by-sku/{skuCode}")
    fun listBySku(@PathVariable skuCode: String): ResponseDto<List<SkuSupplierResponse>> =
        ResponseDto.success(skuSupplierService.listBySkuCode(skuCode))

    @RequirePermission(PurchasePermission.SUPPLIER_READ)
    @GetMapping("/by-supplier/{supplierCode}")
    fun listBySupplier(@PathVariable supplierCode: String): ResponseDto<List<SkuSupplierResponse>> =
        ResponseDto.success(skuSupplierService.listBySupplierCode(supplierCode))

    @RequirePermission(PurchasePermission.SUPPLIER_WRITE)
    @PostMapping
    fun upsert(@Valid @RequestBody request: UpsertSkuSupplierRequest): ResponseDto<SkuSupplierResponse> =
        ResponseDto.success(skuSupplierService.upsert(request))

    @RequirePermission(PurchasePermission.SUPPLIER_WRITE)
    @PutMapping("/{id}/default")
    fun setDefault(@PathVariable id: Long): ResponseDto<SkuSupplierResponse> =
        ResponseDto.success(skuSupplierService.setDefault(id))

    @RequirePermission(PurchasePermission.SUPPLIER_WRITE)
    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ResponseDto<Map<String, Boolean>> {
        skuSupplierService.deleteById(id)
        return ResponseDto.success(mapOf("deleted" to true))
    }

    @RequirePermission(PurchasePermission.SUPPLIER_READ, PurchasePermission.ORDER_READ, logical = LogicalMode.ANY)
    @PostMapping("/quote")
    fun quote(@Valid @RequestBody request: SkuQuoteBatchRequest): ResponseDto<SkuQuoteBatchResponse> =
        ResponseDto.success(skuSupplierService.quote(request))
}
