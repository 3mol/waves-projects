package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeDefResponse
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.dto.UpdateAttributeDefRequest
import cc.miaooo.waves.goods.entity.AttributeDef
import cc.miaooo.waves.goods.repository.AttributeDefRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class AttributeDefService(private val attributeDefRepository: AttributeDefRepository) {

    fun createAttributeDef(request: CreateAttributeDefRequest): AttributeDefResponse {
        if (attributeDefRepository.existsByCode(request.code)) {
            throw BusinessException(BusinessException.ATTR_DEF_CODE_DUPLICATE, "属性编码已存在: ${request.code}")
        }
        val attrDef = AttributeDef().apply {
            code = request.code
            name = request.name
            valueType = request.valueType
            unit = request.unit
            options = request.options.toMutableList()
        }
        attributeDefRepository.save(attrDef)
        return toResponse(attrDef)
    }

    fun getAttributeDefById(id: Long): AttributeDefResponse {
        val attrDef = attributeDefRepository.findById(id)
            ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $id")
        return toResponse(attrDef)
    }

    fun getAttributeDefByCode(code: String): AttributeDefResponse {
        val attrDef = attributeDefRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $code")
        return toResponse(attrDef)
    }

    fun updateAttributeDefByCode(code: String, request: UpdateAttributeDefRequest): AttributeDefResponse {
        val attrDef = attributeDefRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $code")
        attrDef.apply {
            name = request.name
            valueType = request.valueType
            unit = request.unit
            options = request.options.toMutableList()
        }
        attributeDefRepository.save(attrDef)
        return toResponse(attrDef)
    }

    fun listAttributeDefs(pageable: Pageable): PageResponse<AttributeDefResponse> =
        attributeDefRepository.findAll(pageable).toResponse(::toResponse)

    fun findByCode(code: String): AttributeDef? {
        return attributeDefRepository.findByCode(code)
    }

    private fun toResponse(attrDef: AttributeDef) = AttributeDefResponse(
        id = attrDef.id,
        code = attrDef.code,
        name = attrDef.name,
        valueType = attrDef.valueType,
        unit = attrDef.unit,
        options = attrDef.options.toList(),
        createdAt = attrDef.createdAt,
        updatedAt = attrDef.updatedAt
    )

}
