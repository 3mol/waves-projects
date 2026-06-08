package cc.miaooo.waves.goods.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.dto.AttributeGroupItemResponse
import cc.miaooo.waves.goods.dto.AttributeGroupResponse
import cc.miaooo.waves.goods.dto.CreateAttributeGroupRequest
import cc.miaooo.waves.goods.entity.AttributeGroup
import cc.miaooo.waves.goods.entity.AttributeGroupItem
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class AttributeGroupService(
    private val attributeDefService: AttributeDefService
) {

    private val groupMap = ConcurrentHashMap<Long, AttributeGroup>()
    private val idGenerator = AtomicLong(1)

    fun createAttributeGroup(request: CreateAttributeGroupRequest): AttributeGroupResponse {
        if (groupMap.values.any { it.groupCode == request.groupCode }) {
            throw BusinessException(BusinessException.ATTR_GROUP_CODE_DUPLICATE, "属性组编码已存在: ${request.groupCode}")
        }
        for (item in request.items) {
            if (attributeDefService.findByCode(item.attributeCode) == null) {
                throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: ${item.attributeCode}")
            }
        }
        val group = AttributeGroup().apply {
            groupCode = request.groupCode
            name = request.name
            items = request.items.map { AttributeGroupItem(it.attributeCode, it.required) }.toMutableList()
        }
        group.id = idGenerator.getAndIncrement()
        groupMap[group.id!!] = group
        return toResponse(group)
    }

    fun getAttributeGroupById(id: Long): AttributeGroupResponse {
        val group = groupMap[id]
            ?: throw BusinessException(BusinessException.ATTR_GROUP_NOT_FOUND, "属性组不存在: $id")
        return toResponse(group)
    }

    fun listAttributeGroups(): List<AttributeGroupResponse> {
        return groupMap.values.map { toResponse(it) }
    }

    fun findByGroupCode(groupCode: String): AttributeGroup? {
        return groupMap.values.find { it.groupCode == groupCode }
    }

    fun resolveAttributeCodes(groupCodes: List<String>, extraCodes: List<String>): List<AttributeGroupItem> {
        val result = mutableListOf<AttributeGroupItem>()
        val seen = mutableSetOf<String>()

        for (groupCode in groupCodes) {
            val group = findByGroupCode(groupCode)
                ?: throw BusinessException(BusinessException.ATTR_GROUP_NOT_FOUND, "属性组不存在: $groupCode")
            for (item in group.items) {
                if (seen.add(item.attributeCode)) {
                    result.add(item)
                }
            }
        }

        for (code in extraCodes) {
            if (seen.add(code)) {
                if (attributeDefService.findByCode(code) == null) {
                    throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: $code")
                }
                result.add(AttributeGroupItem(code, false))
            }
        }

        return result
    }

    private fun toResponse(group: AttributeGroup): AttributeGroupResponse {
        val itemResponses = group.items.map { item ->
            val attrDef = attributeDefService.findByCode(item.attributeCode)
                ?: throw BusinessException(BusinessException.ATTR_DEF_NOT_FOUND, "属性定义不存在: ${item.attributeCode}")
            AttributeGroupItemResponse(
                attributeCode = item.attributeCode,
                attributeName = attrDef.name,
                valueType = attrDef.valueType,
                unit = attrDef.unit,
                options = attrDef.options.toList(),
                required = item.required
            )
        }
        return AttributeGroupResponse(
            id = group.id,
            groupCode = group.groupCode,
            name = group.name,
            items = itemResponses,
            createdAt = group.createdAt,
            updatedAt = group.updatedAt
        )
    }

}
