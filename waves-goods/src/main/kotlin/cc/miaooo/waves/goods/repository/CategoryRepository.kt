package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Category

interface CategoryRepository : Repository<Category, Long> {

    fun findByCode(code: String): Category?

    fun existsByCode(code: String): Boolean
}
