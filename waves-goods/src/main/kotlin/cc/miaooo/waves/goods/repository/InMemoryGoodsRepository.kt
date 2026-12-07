package cc.miaooo.waves.goods.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.goods.entity.Goods
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryGoodsRepository : InMemoryRepository<Goods>(), GoodsRepository {

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Goods? =
        store.values.firstOrNull { it.shopCode == shopCode && it.platformSku == platformSku }

    override fun existsByShopCodeAndPlatformSku(shopCode: String, platformSku: String): Boolean =
        store.values.any { it.shopCode == shopCode && it.platformSku == platformSku }

    override fun listByPlatformSku(platformSku: String): List<Goods> =
        store.values.filter { it.platformSku == platformSku }.toList()

    override fun listByRelatedSkuCode(skuCode: String): List<Goods> =
        store.values.filter { it.relatedSkuCode == skuCode }.toList()

    override fun listBySalesStatus(status: SalesStatus): List<Goods> =
        store.values.filter { it.salesStatus == status }.toList()

    override fun listByShopCode(shopCode: String, salesStatus: SalesStatus?): List<Goods> =
        store.values
            .filter { it.shopCode == shopCode && (salesStatus == null || it.salesStatus == salesStatus) }
            .sortedByDescending { it.id ?: 0L }

    override fun search(
        shopCode: String?,
        salesPlatform: String?,
        salesStatus: SalesStatus?,
        pageable: Pageable,
    ): Page<Goods> {
        val matched = store.values
            .filter { shopCode == null || it.shopCode == shopCode }
            .filter { salesPlatform == null || it.salesPlatform.equals(salesPlatform, ignoreCase = true) }
            .filter { salesStatus == null || it.salesStatus == salesStatus }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
