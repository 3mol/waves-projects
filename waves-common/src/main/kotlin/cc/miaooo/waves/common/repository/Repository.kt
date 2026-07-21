package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface Repository<T : BaseEntity, ID> {

    fun save(entity: T): T

    fun findById(id: ID): T?

    fun findAll(): List<T>

    fun findAll(pageable: Pageable): Page<T>

    fun deleteById(id: ID): Boolean
}
