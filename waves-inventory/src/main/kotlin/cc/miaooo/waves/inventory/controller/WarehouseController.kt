package cc.miaooo.waves.inventory.controller

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.WarehouseResponse
import cc.miaooo.waves.inventory.service.WarehouseService
import jakarta.validation.Valid
import org.springframework.data.domain.PageRequest
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/warehouse")
class WarehouseController(private val warehouseService: WarehouseService) {

    @PostMapping
    fun create(@Valid @RequestBody request: CreateWarehouseRequest): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.create(request))
    }

    @PutMapping("/code/{warehouseCode}")
    fun updateByCode(
        @PathVariable warehouseCode: String,
        @Valid @RequestBody request: UpdateWarehouseRequest
    ): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.updateByCode(warehouseCode, request))
    }

    @GetMapping("/code/{warehouseCode}")
    fun getByCode(@PathVariable warehouseCode: String): ResponseDto<WarehouseResponse> {
        return ResponseDto.success(warehouseService.getByCode(warehouseCode))
    }

    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) type: WarehouseType?,
    ): ResponseDto<PageResponse<WarehouseResponse>> {
        return ResponseDto.success(warehouseService.list(PageRequest.of(page, size), type))
    }
}
