package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.CreateDictItemRequest
import cc.miaooo.waves.base.dto.CreateDictTypeRequest
import cc.miaooo.waves.base.dto.DictItemResponse
import cc.miaooo.waves.base.dto.DictOptionResponse
import cc.miaooo.waves.base.dto.DictTypeResponse
import cc.miaooo.waves.base.dto.DictValidationResponse
import cc.miaooo.waves.base.dto.UpdateDictItemRequest
import cc.miaooo.waves.base.dto.UpdateDictTypeRequest
import cc.miaooo.waves.base.entity.DictItem
import cc.miaooo.waves.base.entity.DictType
import cc.miaooo.waves.base.repository.DictItemRepository
import cc.miaooo.waves.base.repository.DictTypeRepository
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class DictService(
    private val dictTypeRepository: DictTypeRepository,
    private val dictItemRepository: DictItemRepository,
) {

    fun createType(request: CreateDictTypeRequest): DictTypeResponse {
        val normalized = normalizeCode(request.code)
        if (dictTypeRepository.existsByCode(normalized)) {
            throw BusinessException(
                BusinessException.DICT_TYPE_CODE_DUPLICATE,
                "字典类型编码已存在: $normalized",
            )
        }
        val entity = DictType().apply {
            code = normalized
            name = request.name.trim()
            description = request.description.trim()
            builtIn = false
            status = 1
        }
        return toTypeResponse(dictTypeRepository.save(entity))
    }

    fun updateType(code: String, request: UpdateDictTypeRequest): DictTypeResponse {
        val normalized = normalizeCode(code)
        val entity = dictTypeRepository.findByCode(normalized)
            ?: throw BusinessException(
                BusinessException.DICT_TYPE_NOT_FOUND,
                "字典类型不存在: $normalized",
            )
        if (entity.builtIn && request.status == 0) {
            throw BusinessException(
                BusinessException.DICT_TYPE_BUILT_IN_IMMUTABLE,
                "系统内置字典类型不可停用: $normalized",
            )
        }
        entity.apply {
            name = request.name.trim()
            description = request.description.trim()
            status = request.status
        }
        return toTypeResponse(dictTypeRepository.save(entity))
    }

    @Transactional(readOnly = true)
    fun getType(code: String): DictTypeResponse {
        val normalized = normalizeCode(code)
        val entity = dictTypeRepository.findByCode(normalized)
            ?: throw BusinessException(
                BusinessException.DICT_TYPE_NOT_FOUND,
                "字典类型不存在: $normalized",
            )
        return toTypeResponse(entity)
    }

    @Transactional(readOnly = true)
    fun listTypes(pageable: Pageable, status: Int? = null, keyword: String? = null): PageResponse<DictTypeResponse> {
        return dictTypeRepository.search(status, keyword, pageable).toResponse(::toTypeResponse)
    }

    fun createItem(typeCode: String, request: CreateDictItemRequest): DictItemResponse {
        val normalizedType = requireExistingType(typeCode).code
        val normalizedItem = normalizeCode(request.itemCode)
        if (dictItemRepository.existsByDictTypeCodeAndItemCode(normalizedType, normalizedItem)) {
            throw BusinessException(
                BusinessException.DICT_ITEM_CODE_DUPLICATE,
                "字典项编码已存在: $normalizedType/$normalizedItem",
            )
        }
        val entity = DictItem().apply {
            dictTypeCode = normalizedType
            itemCode = normalizedItem
            itemLabel = request.itemLabel.trim()
            sortOrder = request.sortOrder
            extraJson = request.extraJson?.trim()?.takeIf { it.isNotEmpty() }
            status = 1
        }
        return toItemResponse(dictItemRepository.save(entity))
    }

    fun updateItem(typeCode: String, itemCode: String, request: UpdateDictItemRequest): DictItemResponse {
        val normalizedType = requireExistingType(typeCode).code
        val normalizedItem = normalizeCode(itemCode)
        val entity = dictItemRepository.findByDictTypeCodeAndItemCode(normalizedType, normalizedItem)
            ?: throw BusinessException(
                BusinessException.DICT_ITEM_NOT_FOUND,
                "字典项不存在: $normalizedType/$normalizedItem",
            )
        entity.apply {
            itemLabel = request.itemLabel.trim()
            sortOrder = request.sortOrder
            extraJson = request.extraJson?.trim()?.takeIf { it.isNotEmpty() }
            status = request.status
        }
        return toItemResponse(dictItemRepository.save(entity))
    }

    @Transactional(readOnly = true)
    fun listItems(typeCode: String, status: Int? = null): List<DictItemResponse> {
        val normalizedType = requireExistingType(typeCode).code
        return dictItemRepository.findByDictTypeCode(normalizedType, status).map(::toItemResponse)
    }

    @Transactional(readOnly = true)
    fun listOptions(typeCode: String): List<DictOptionResponse> {
        val type = requireExistingType(typeCode)
        if (type.status != 1) {
            return emptyList()
        }
        return dictItemRepository.findByDictTypeCode(type.code, 1)
            .map { DictOptionResponse(code = it.itemCode, label = it.itemLabel) }
    }

    @Transactional(readOnly = true)
    fun validateCodes(typeCode: String, codes: List<String>): DictValidationResponse {
        val type = requireExistingType(typeCode)
        val normalizedInputs = codes.map(::normalizeCode).filter { it.isNotEmpty() }.distinct()
        if (type.status != 1) {
            return DictValidationResponse(
                typeCode = type.code,
                valid = normalizedInputs.isEmpty(),
                invalidCodes = normalizedInputs,
            )
        }
        val enabledSet = dictItemRepository.findByDictTypeCode(type.code, 1)
            .map { it.itemCode }
            .toSet()
        val invalid = normalizedInputs.filterNot { it in enabledSet }
        return DictValidationResponse(
            typeCode = type.code,
            valid = invalid.isEmpty(),
            invalidCodes = invalid,
        )
    }

    private fun requireExistingType(typeCode: String): DictType {
        val normalized = normalizeCode(typeCode)
        return dictTypeRepository.findByCode(normalized)
            ?: throw BusinessException(
                BusinessException.DICT_TYPE_NOT_FOUND,
                "字典类型不存在: $normalized",
            )
    }

    private fun normalizeCode(raw: String): String = raw.trim().uppercase()

    private fun toTypeResponse(entity: DictType): DictTypeResponse = DictTypeResponse(
        id = entity.id,
        code = entity.code,
        name = entity.name,
        description = entity.description,
        builtIn = entity.builtIn,
        status = entity.status,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )

    private fun toItemResponse(entity: DictItem): DictItemResponse = DictItemResponse(
        id = entity.id,
        dictTypeCode = entity.dictTypeCode,
        itemCode = entity.itemCode,
        itemLabel = entity.itemLabel,
        sortOrder = entity.sortOrder,
        extraJson = entity.extraJson,
        status = entity.status,
        createdAt = entity.createdAt,
        updatedAt = entity.updatedAt,
    )
}
