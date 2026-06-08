package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeDefResponse
import cc.miaooo.waves.goods.dto.CreateAttributeDefRequest
import cc.miaooo.waves.goods.entity.AttributeDef
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class AttributeDefService {

    private val attrDefMap = ConcurrentHashMap<Long, AttributeDef>()
    private val idGenerator = AtomicLong(1)

    fun createAttributeDef(request: CreateAttributeDefRequest): AttributeDefResponse {
        if (attrDefMap.values.any { it.code == request.code }) {
            throw BusinessException(BusinessException.ATTR_DEF_CODE_DUPLICATE, "属性编码已存在: ${request.code}")
        }
        val attrDef = AttributeDef().apply {
            code = request.code
            name = request.name
            valueType = request.valueType
            unit = request.unit
            options = request.options.toMutableList()
        }
        attrDef.id = idGenerator.getAndIncrement()
        attrDefMap[attrDef.id!!] = attrDef
        return toResponse(attrDef)
    }

    fun getAttributeDefById(id: Long): AttributeDefResponse {
        val attrDef = attrDefMap[id]
            ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $id")
        return toResponse(attrDef)
    }

    fun getAttributeDefByCode(code: String): AttributeDefResponse {
        val attrDef = attrDefMap.values.find { it.code == code }
            ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $code")
        return toResponse(attrDef)
    }

    fun listAttributeDefs(): List<AttributeDefResponse> {
        return attrDefMap.values.map { toResponse(it) }
    }

    fun findByCode(code: String): AttributeDef? {
        return attrDefMap.values.find { it.code == code }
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
