package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.WarehouseResponse
import cc.miaooo.waves.inventory.security.InventoryPermission
import cc.miaooo.waves.inventory.security.RequirePermission
import cc.miaooo.waves.inventory.service.WarehouseService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/warehouse")
class WarehouseController(private val warehouseService: WarehouseService) {

    @RequirePermission(InventoryPermission.WAREHOUSE_WRITE)
    @PostMapping
    fun create(@Valid @RequestBody request: CreateWarehouseRequest): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.create(request))
    }

    @RequirePermission(InventoryPermission.WAREHOUSE_WRITE)
    @PutMapping("/code/{warehouseCode}")
    fun updateByCode(
        @PathVariable warehouseCode: String,
        @Valid @RequestBody request: UpdateWarehouseRequest,
    ): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.updateByCode(warehouseCode, request))
    }

    @RequirePermission(InventoryPermission.WAREHOUSE_READ)
    @GetMapping("/code/{warehouseCode}")
    fun getByCode(@PathVariable warehouseCode: String): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.getByCode(warehouseCode))
    }

    @RequirePermission(InventoryPermission.WAREHOUSE_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) type: WarehouseType?,
        @RequestParam(required = false) countryCode: String?,
        @RequestParam(required = false) regionCode: String?,
    ): ResponseDto<PageResponse<WarehouseResponse>> {
        return ResponseDto.success(
            warehouseService.list(PageRequest.of(page, size), type, countryCode, regionCode),
        )
    }
}
