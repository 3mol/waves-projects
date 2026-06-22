package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.WarehouseResponse
import cc.miaooo.waves.inventory.entity.Warehouse
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class WarehouseService {

    private val warehouseMap = ConcurrentHashMap<Long, Warehouse>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreateWarehouseRequest): WarehouseResponse {
        if (warehouseMap.values.any { it.code == request.code }) {
            throw BusinessException(
                BusinessException.WAREHOUSE_CODE_DUPLICATE,
                "仓库编码已存在: ${request.code}"
            )
        }
        val w = Warehouse().apply {
            id = idGenerator.getAndIncrement()
            code = request.code
            name = request.name
            address = request.address
            type = request.type
            status = 1
        }
        warehouseMap[w.id!!] = w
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

    fun list(): List<WarehouseResponse> {
        return warehouseMap.values.map { toResponse(it) }
    }

    fun findByCode(code: String): Warehouse? {
        return warehouseMap.values.find { it.code == code }
    }

    fun existsByCode(code: String): Boolean = warehouseMap.values.any { it.code == code }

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
