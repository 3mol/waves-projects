package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.AttributeGroup

interface AttributeGroupRepository : Repository<AttributeGroup, Long> {

    fun findByGroupCode(groupCode: String): AttributeGroup?

    fun existsByGroupCode(groupCode: String): Boolean
}
