package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.Sku
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySkuRepository : InMemoryRepository<Sku>(), SkuRepository {

    override fun findBySkuCode(skuCode: String): Sku? =
        store.values.find { it.skuCode == skuCode }

    override fun existsBySkuCode(skuCode: String): Boolean =
        store.values.any { it.skuCode == skuCode }

    override fun listBySpuCode(spuCode: String): List<Sku> =
        store.values.filter { it.spuCode == spuCode }.toList()

    override fun findBySkuCodeIn(skuCodes: List<String>): List<Sku> {
        val codes = skuCodes.toSet()
        return store.values.filter { it.skuCode in codes }.toList()
    }
}
