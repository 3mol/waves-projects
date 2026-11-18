package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.goods.entity.Sku

interface SkuRepository : Repository<Sku, Long> {

    fun findBySkuCode(skuCode: String): Sku?

    fun existsBySkuCode(skuCode: String): Boolean

    fun listBySpuCode(spuCode: String): List<Sku>

    fun findBySkuCodeIn(skuCodes: List<String>): List<Sku>
}
