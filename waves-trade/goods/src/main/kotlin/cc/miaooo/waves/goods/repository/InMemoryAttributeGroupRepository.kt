package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.AttributeGroup
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryAttributeGroupRepository : InMemoryRepository<AttributeGroup>(), AttributeGroupRepository {

    override fun findByGroupCode(groupCode: String): AttributeGroup? =
        store.values.find { it.groupCode == groupCode }

    override fun existsByGroupCode(groupCode: String): Boolean =
        store.values.any { it.groupCode == groupCode }
}
