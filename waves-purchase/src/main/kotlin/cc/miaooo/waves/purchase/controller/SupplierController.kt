package cc.miaooo.waves.purchase.controller

import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SupplierResponse
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.service.SupplierService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/supplier")
class SupplierController(private val supplierService: SupplierService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateSupplierRequest): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.create(request))
    }

    @PutMapping("/code/{supplierCode}")
    fun updateByCode(
        @PathVariable supplierCode: String,
        @Valid @RequestBody request: UpdateSupplierRequest
    ): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.updateByCode(supplierCode, request))
    }

    @GetMapping("/code/{supplierCode}")
    fun getByCode(@PathVariable supplierCode: String): ResponseDto<SupplierResponse> {
        return ResponseDto.success(supplierService.getByCode(supplierCode))
    }

    @GetMapping
    fun list(): ResponseDto<List<SupplierResponse>> {
        return ResponseDto.success(supplierService.list())
    }
}
