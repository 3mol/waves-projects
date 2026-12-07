package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.SellableInventorySnapshot
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySellableInventorySnapshotRepository :
    InMemoryRepository<SellableInventorySnapshot>(),
    SellableInventorySnapshotRepository {

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): SellableInventorySnapshot? =
        store.values.find { it.shopCode == shopCode && it.platformSku == platformSku }

    override fun listBySkuCode(skuCode: String): List<SellableInventorySnapshot> =
        store.values.filter { it.skuCode == skuCode }.sortedWith(compareBy({ it.shopCode }, { it.platformSku }))

    override fun listByShopCode(shopCode: String): List<SellableInventorySnapshot> =
        store.values.filter { it.shopCode == shopCode }.sortedBy { it.platformSku }

    override fun search(
        shopCode: String?,
        skuCode: String?,
        platformSku: String?,
        pageable: Pageable,
    ): Page<SellableInventorySnapshot> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val normPlatformSku = platformSku?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normSku == null || it.skuCode == normSku }
            .filter { normPlatformSku == null || it.platformSku == normPlatformSku }
            .sortedWith(compareBy({ it.shopCode }, { it.platformSku }))
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun findDistinctSkuCodes(): Set<String> =
        store.values.map { it.skuCode }.toSet()
}
