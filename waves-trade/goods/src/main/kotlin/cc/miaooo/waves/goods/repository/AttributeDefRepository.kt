package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.AttributeDef

interface AttributeDefRepository : Repository<AttributeDef, Long> {

    fun findByCode(code: String): AttributeDef?

    fun existsByCode(code: String): Boolean
}
