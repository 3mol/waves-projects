package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SupplierResponse
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.entity.Supplier
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class SupplierService {

    private val supplierMap = ConcurrentHashMap<Long, Supplier>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreateSupplierRequest): SupplierResponse {
        if (supplierMap.values.any { it.code == request.code }) {
            throw BusinessException(
                BusinessException.SUPPLIER_CODE_DUPLICATE,
                "供应商编码已存在: ${request.code}"
            )
        }
        val supplier = Supplier().apply {
            id = idGenerator.getAndIncrement()
            code = request.code
            name = request.name
            contactName = request.contactName
            contactPhone = request.contactPhone
            address = request.address
            status = 1
        }
        supplierMap[supplier.id!!] = supplier
        return toResponse(supplier)
    }

    fun updateByCode(code: String, request: UpdateSupplierRequest): SupplierResponse {
        val supplier = findByCode(code)
            ?: throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: $code"
            )
        supplier.apply {
            name = request.name
            contactName = request.contactName
            contactPhone = request.contactPhone
            address = request.address
            status = request.status
        }
        return toResponse(supplier)
    }

    fun getByCode(code: String): SupplierResponse {
        val supplier = findByCode(code)
            ?: throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: $code"
            )
        return toResponse(supplier)
    }

    fun list(): List<SupplierResponse> {
        return supplierMap.values.map { toResponse(it) }
    }

    fun findByCode(code: String): Supplier? {
        return supplierMap.values.find { it.code == code }
    }

    private fun toResponse(supplier: Supplier): SupplierResponse {
        return SupplierResponse(
            id = supplier.id,
            code = supplier.code,
            name = supplier.name,
            contactName = supplier.contactName,
            contactPhone = supplier.contactPhone,
            address = supplier.address,
            status = supplier.status
        )
    }
}
