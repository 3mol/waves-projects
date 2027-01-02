package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SupplierResponse
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.entity.Supplier
import cc.miaooo.waves.purchase.repository.SupplierRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class SupplierService(private val supplierRepository: SupplierRepository) {

    fun create(request: CreateSupplierRequest): SupplierResponse {
        if (supplierRepository.existsByCode(request.code)) {
            throw BusinessException(
                BusinessException.SUPPLIER_CODE_DUPLICATE,
                "供应商编码已存在: ${request.code}"
            )
        }
        val supplier = Supplier().apply {
            code = request.code
            name = request.name
            contactName = request.contactName
            contactPhone = request.contactPhone
            address = request.address
            status = 1
        }
        supplierRepository.save(supplier)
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

    fun list(pageable: Pageable): PageResponse<SupplierResponse> =
        supplierRepository.findAll(pageable).toResponse(::toResponse)

    fun findByCode(code: String): Supplier? {
        return supplierRepository.findByCode(code)
    }

    private fun toResponse(supplier: Supplier): SupplierResponse {
        return SupplierResponse(
            id = supplier.id,
            code = supplier.code,
            name = supplier.name,
            contactName = supplier.contactName,
            contactPhone = supplier.contactPhone,
            address = supplier.address,
            status = supplier.status,
            createdAt = supplier.createdAt,
            updatedAt = supplier.updatedAt,
        )
    }
}
