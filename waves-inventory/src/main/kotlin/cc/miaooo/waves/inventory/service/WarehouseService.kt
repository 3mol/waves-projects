package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.WarehouseResponse
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class WarehouseService(private val warehouseRepository: WarehouseRepository) {

    fun create(request: CreateWarehouseRequest): WarehouseResponse {
        if (warehouseRepository.existsByCode(request.code)) {
            throw BusinessException(
                BusinessException.WAREHOUSE_CODE_DUPLICATE,
                "仓库编码已存在: ${request.code}"
            )
        }
        val w = Warehouse().apply {
            code = request.code
            name = request.name
            address = request.address
            type = request.type
            status = 1
        }
        warehouseRepository.save(w)
        return toResponse(w)
    }

    fun updateByCode(code: String, request: UpdateWarehouseRequest): WarehouseResponse {
        val w = findByCode(code)
            ?: throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: $code"
            )
        w.apply {
            name = request.name
            address = request.address
            type = request.type
            status = request.status
        }
        warehouseRepository.save(w)
        return toResponse(w)
    }

    fun getByCode(code: String): WarehouseResponse {
        val w = findByCode(code)
            ?: throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: $code"
            )
        return toResponse(w)
    }

    fun list(pageable: Pageable, type: WarehouseType? = null): PageResponse<WarehouseResponse> {
        val page = if (type == null) {
            warehouseRepository.findAll(pageable)
        } else {
            warehouseRepository.findByType(type, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun findByCode(code: String): Warehouse? = warehouseRepository.findByCode(code)

    fun existsByCode(code: String): Boolean = warehouseRepository.existsByCode(code)

    private fun toResponse(w: Warehouse): WarehouseResponse {
        return WarehouseResponse(
            id = w.id,
            code = w.code,
            name = w.name,
            address = w.address,
            type = w.type,
            status = w.status
        )
    }
}
