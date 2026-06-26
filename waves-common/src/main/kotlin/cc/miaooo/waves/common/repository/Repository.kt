package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity

interface Repository<T : BaseEntity, ID> {

    fun save(entity: T): T

    fun findById(id: ID): T?

    fun findAll(): List<T>

    fun deleteById(id: ID): Boolean
}
