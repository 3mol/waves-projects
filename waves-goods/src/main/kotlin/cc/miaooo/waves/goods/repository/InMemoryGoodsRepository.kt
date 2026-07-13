package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.Goods
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryGoodsRepository : InMemoryRepository<Goods>(), GoodsRepository {

    override fun findByPlatformSku(platformSku: String): Goods? =
        store.values.firstOrNull { it.platformSku == platformSku }

    override fun existsByPlatformSku(platformSku: String): Boolean =
        store.values.any { it.platformSku == platformSku }

    override fun listByRelatedSkuCode(skuCode: String): List<Goods> =
        store.values.filter { it.relatedSkuCode == skuCode }.toList()

    override fun listBySalesStatus(status: SalesStatus): List<Goods> =
        store.values.filter { it.salesStatus == status }.toList()
}
