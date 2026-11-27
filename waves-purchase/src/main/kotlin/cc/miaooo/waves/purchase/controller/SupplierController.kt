package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SupplierResponse
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.security.PurchasePermission
import cc.miaooo.waves.purchase.security.RequirePermission
import cc.miaooo.waves.purchase.service.SupplierService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/supplier")
class SupplierController(private val supplierService: SupplierService) {

    @RequirePermission(PurchasePermission.SUPPLIER_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateSupplierRequest): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.create(request))
    }

    @RequirePermission(PurchasePermission.SUPPLIER_WRITE)
    @PutMapping("/code/{supplierCode}")
    fun updateByCode(
        @PathVariable supplierCode: String,
        @Valid @RequestBody request: UpdateSupplierRequest
    ): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.updateByCode(supplierCode, request))
    }

    @RequirePermission(PurchasePermission.SUPPLIER_READ)
    @GetMapping("/code/{supplierCode}")
    fun getByCode(@PathVariable supplierCode: String): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.getByCode(supplierCode))
    }

    @RequirePermission(PurchasePermission.SUPPLIER_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ResponseDto<PageResponse<SupplierResponse>> {
        return ResponseDto.success(supplierService.list(PageRequest.of(page, size)))
    }
}
