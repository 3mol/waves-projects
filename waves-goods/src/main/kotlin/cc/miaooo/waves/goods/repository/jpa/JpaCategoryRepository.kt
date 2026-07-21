package cc.miaooo.waves.goods.repository.jpa

import cc.miaooo.waves.goods.entity.Category
import cc.miaooo.waves.goods.repository.CategoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaCategoryRepositoryInner : JpaRepository<Category, Long> {
    fun findByCode(code: String): Category?
    fun existsByCode(code: String): Boolean
}

@Repository
@Profile("db")
class JpaCategoryRepositoryAdapter(
    private val inner: JpaCategoryRepositoryInner,
) : CategoryRepository {

    override fun save(entity: Category): Category = inner.save(entity)

    override fun findById(id: Long): Category? = inner.findById(id).orElse(null)

    override fun findAll(): List<Category> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Category> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(code: String): Category? = inner.findByCode(code)

    override fun existsByCode(code: String): Boolean = inner.existsByCode(code)
}
