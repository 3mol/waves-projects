package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.AttributeDef
import cc.miaooo.waves.goods.repository.AttributeDefRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaAttributeDefRepositoryInner : JpaRepository<AttributeDef, Long> {
    fun findByCode(code: String): AttributeDef?
    fun existsByCode(code: String): Boolean
}

@Repository
@Profile("db")
class JpaAttributeDefRepositoryAdapter(
    private val inner: JpaAttributeDefRepositoryInner,
) : AttributeDefRepository {

    override fun save(entity: AttributeDef): AttributeDef = inner.save(entity)

    override fun findById(id: Long): AttributeDef? = inner.findById(id).orElse(null)

    override fun findAll(): List<AttributeDef> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<AttributeDef> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): AttributeDef? = inner.findByCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)
}
