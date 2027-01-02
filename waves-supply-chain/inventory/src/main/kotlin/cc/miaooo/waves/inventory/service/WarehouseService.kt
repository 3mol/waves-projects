package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import cc.miaooo.waves.common.enum.WarehouseType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.dto.CreateWarehouseRequest
import cc.miaooo.waves.inventory.dto.UpdateWarehouseRequest
import cc.miaooo.waves.inventory.dto.WarehouseResponse
import cc.miaooo.waves.inventory.entity.Warehouse
import cc.miaooo.waves.inventory.repository.WarehouseRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class WarehouseService @Autowired constructor(
    private val warehouseRepository: WarehouseRepository,
    private val baseReferenceValidator: BaseReferenceValidator = NoOpBaseReferenceValidator,
    private val recalcTrigger: ChannelRecalcTrigger? = null,
) {

    fun create(request: CreateWarehouseRequest): WarehouseResponse {
        if (warehouseRepository.existsByCode(request.code)) {
            throw BusinessException(
                BusinessException.WAREHOUSE_CODE_DUPLICATE,
                "仓库编码已存在: ${request.code}",
            )
        }
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        val normalizedRegion = normalizeAndValidateRegion(request.regionCode)
        val w = Warehouse().apply {
            code = request.code
            name = request.name
            address = request.address
            type = request.type
            countryCode = normalizedCountry
            regionCode = normalizedRegion
            status = 1
        }
        warehouseRepository.save(w)
        return toResponse(w)
    }

    fun updateByCode(code: String, request: UpdateWarehouseRequest): WarehouseResponse {
        val w = findByCode(code)
            ?: throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: $code",
            )
        val normalizedCountry = normalizeAndValidateCountry(request.countryCode)
        val normalizedRegion = normalizeAndValidateRegion(request.regionCode)
        val previousRegion = w.regionCode
        val previousStatus = w.status
        w.apply {
            name = request.name
            address = request.address
            type = request.type
            countryCode = normalizedCountry
            regionCode = normalizedRegion
            status = request.status
        }
        warehouseRepository.save(w)
        if (previousRegion != normalizedRegion || previousStatus != request.status) {
            recalcTrigger?.enqueueWarehouseSkus(
                warehouseCode = w.code,
                reason = ChannelRecalcTriggerReason.WAREHOUSE_CHANGED,
                referenceCode = w.code,
            )
        }
        return toResponse(w)
    }

    fun getByCode(code: String): WarehouseResponse {
        val w = findByCode(code)
            ?: throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: $code",
            )
        return toResponse(w)
    }

    fun list(
        pageable: Pageable,
        type: WarehouseType? = null,
        countryCode: String? = null,
        regionCode: String? = null,
    ): PageResponse<WarehouseResponse> {
        val normCountry = countryCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normRegion = regionCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val page = if (type == null && normCountry == null && normRegion == null) {
            warehouseRepository.findAll(pageable)
        } else {
            warehouseRepository.search(type, normCountry, normRegion, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun findByCode(code: String): Warehouse? = warehouseRepository.findByCode(code)

    fun existsByCode(code: String): Boolean = warehouseRepository.existsByCode(code)

    private fun normalizeAndValidateCountry(raw: String?): String? {
        val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (!COUNTRY_CODE_REGEX.matches(normalized)) {
            throw BusinessException(
                BusinessException.WAREHOUSE_DICT_INVALID,
                "国家编码必须为 2 位 ISO 字母码: $normalized",
            )
        }
        baseReferenceValidator.validateDictCodes(
            "COUNTRY_CODE",
            listOf(normalized),
            BusinessException.WAREHOUSE_DICT_INVALID,
        )
        return normalized
    }

    private fun normalizeAndValidateRegion(raw: String?): String? {
        val normalized = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        baseReferenceValidator.validateDictCodes(
            "WAREHOUSE_REGION",
            listOf(normalized),
            BusinessException.WAREHOUSE_DICT_INVALID,
        )
        return normalized
    }

    private fun toResponse(w: Warehouse): WarehouseResponse {
        return WarehouseResponse(
            id = w.id,
            code = w.code,
            name = w.name,
            address = w.address,
            type = w.type,
            status = w.status,
            countryCode = w.countryCode,
            regionCode = w.regionCode,
            createdAt = w.createdAt,
            updatedAt = w.updatedAt,
        )
    }

    companion object {
        private val COUNTRY_CODE_REGEX = Regex("^[A-Z]{2}$")
    }
}
