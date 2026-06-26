package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.AttributeDef
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryAttributeDefRepository : InMemoryRepository<AttributeDef>(), AttributeDefRepository {

    override fun findByCode(code: String): AttributeDef? =
        store.values.find { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }
}
