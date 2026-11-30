package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.Shop
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryShopRepository : InMemoryRepository<Shop>(), ShopRepository {

    override fun findByShopCode(shopCode: String): Shop? =
        store.values.find { it.shopCode == shopCode }

    override fun existsByShopCode(shopCode: String): Boolean =
        store.values.any { it.shopCode == shopCode }

    override fun findActive(): List<Shop> =
        store.values.filter { it.status == 1 }.sortedBy { it.shopCode }

    override fun search(
        salesPlatform: SalesPlatform?,
        status: Int?,
        keyword: String?,
        pageable: Pageable,
    ): Page<Shop> {
        val kw = keyword?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { salesPlatform == null || it.salesPlatform == salesPlatform }
            .filter { status == null || it.status == status }
            .filter {
                kw == null ||
                    it.shopCode.lowercase().contains(kw) ||
                    it.shopName.lowercase().contains(kw)
            }
            .sortedBy { it.shopCode }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
