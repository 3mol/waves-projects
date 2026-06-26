package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.Category
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryCategoryRepository : InMemoryRepository<Category>(), CategoryRepository {

    override fun findByCode(code: String): Category? =
        store.values.firstOrNull { it.code == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.code == code }
}
