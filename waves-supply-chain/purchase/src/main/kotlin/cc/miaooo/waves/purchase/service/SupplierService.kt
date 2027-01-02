package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.event.SourcingSupplierPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.CreateSupplierRequest
import cc.miaooo.waves.purchase.dto.SupplierResponse
import cc.miaooo.waves.purchase.dto.UpdateSupplierRequest
import cc.miaooo.waves.purchase.entity.Supplier
import cc.miaooo.waves.purchase.repository.SupplierRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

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
            sourcePlatform = request.sourcePlatform.trim()
            externalMemberId = request.externalMemberId.trim()
            shopUrl = request.shopUrl.trim()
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
            if (request.sourcePlatform.isNotBlank()) sourcePlatform = request.sourcePlatform.trim()
            if (request.externalMemberId.isNotBlank()) externalMemberId = request.externalMemberId.trim()
            if (request.shopUrl.isNotBlank()) shopUrl = request.shopUrl.trim()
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

    /**
     * 采集入库幂等建/复用供应商：
     * - 使用确定性编码 `SUP-{PLATFORM}-{memberId 或名称 SHA-256 前 8 位}`；
     * - 若已存在，仅补全空缺的平台/会员ID/店铺链接/发货地，绝不覆盖人工维护过的名称或联系信息。
     */
    fun findOrCreateFromSourcing(payload: SourcingSupplierPayload, sourcePlatform: String): Supplier {
        val platform = sourcePlatform.trim().lowercase().ifEmpty { "1688" }
        val platformUpper = platform.uppercase().replace(Regex("[^A-Z0-9]+"), "")
        val memberId = payload.memberId?.trim().orEmpty()
        val companyName = payload.companyName.trim()
        val suffix = if (memberId.isNotEmpty()) {
            memberId.replace(Regex("[^A-Za-z0-9_-]"), "").take(32).uppercase()
                .ifEmpty { sha256Short(memberId) }
        } else {
            sha256Short(companyName.ifEmpty { "$platform-UNKNOWN" })
        }
        val code = "SUP-$platformUpper-$suffix".take(64)

        val existing = supplierRepository.findByCode(code)
        if (existing != null) {
            var dirty = false
            if (existing.sourcePlatform.isBlank()) {
                existing.sourcePlatform = platform
                dirty = true
            }
            if (existing.externalMemberId.isBlank() && memberId.isNotEmpty()) {
                existing.externalMemberId = memberId
                dirty = true
            }
            if (existing.shopUrl.isBlank() && !payload.shopUrl.isNullOrBlank()) {
                existing.shopUrl = payload.shopUrl!!.trim()
                dirty = true
            }
            if (existing.address.isBlank() && !payload.shipsFrom.isNullOrBlank()) {
                existing.address = payload.shipsFrom!!.trim()
                dirty = true
            }
            return if (dirty) supplierRepository.save(existing) else existing
        }

        val supplier = Supplier().apply {
            this.code = code
            this.name = companyName.ifEmpty { code }
            this.address = payload.shipsFrom?.trim().orEmpty()
            this.sourcePlatform = platform
            this.externalMemberId = memberId
            this.shopUrl = payload.shopUrl?.trim().orEmpty()
            this.status = 1
        }
        return supplierRepository.save(supplier)
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
        return bytes.joinToString("") { "%02X".format(it) }.take(8)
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
            sourcePlatform = supplier.sourcePlatform,
            externalMemberId = supplier.externalMemberId,
            shopUrl = supplier.shopUrl,
            createdAt = supplier.createdAt,
            updatedAt = supplier.updatedAt,
        )
    }
}
