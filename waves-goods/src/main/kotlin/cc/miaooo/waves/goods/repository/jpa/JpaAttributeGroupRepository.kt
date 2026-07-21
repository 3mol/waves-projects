package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.AttributeGroup
import cc.miaooo.waves.goods.repository.AttributeGroupRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaAttributeGroupRepositoryInner : JpaRepository<AttributeGroup, Long> {
    fun findByGroupCode(groupCode: String): AttributeGroup?
    fun existsByGroupCode(groupCode: String): Boolean
}

@Repository
@Profile("db")
class JpaAttributeGroupRepositoryAdapter(
    private val inner: JpaAttributeGroupRepositoryInner,
) : AttributeGroupRepository {

    override fun save(entity: AttributeGroup): AttributeGroup = inner.save(entity)

    override fun findById(id: Long): AttributeGroup? = inner.findById(id).orElse(null)

    override fun findAll(): List<AttributeGroup> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<AttributeGroup> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByGroupCode(groupCode: String): AttributeGroup? = inner.findByGroupCode(groupCode)

    override fun existsByGroupCode(groupCode: String): Boolean = inner.existsByGroupCode(groupCode)
}
