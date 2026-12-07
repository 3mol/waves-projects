package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.LogicalInventory
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryLogicalInventoryRepository :
    InMemoryRepository<LogicalInventory>(),
    LogicalInventoryRepository {

    override fun findByShopCodeAndSkuCode(shopCode: String, skuCode: String): LogicalInventory? =
        store.values.find { it.shopCode == shopCode && it.skuCode == skuCode }

    override fun listBySkuCode(skuCode: String): List<LogicalInventory> =
        store.values.filter { it.skuCode == skuCode }.sortedBy { it.shopCode }

    override fun listByShopCode(shopCode: String): List<LogicalInventory> =
        store.values.filter { it.shopCode == shopCode }.sortedBy { it.skuCode }

    override fun search(
        shopCode: String?,
        skuCode: String?,
        scopeKey: String?,
        pageable: Pageable,
    ): Page<LogicalInventory> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val normScope = scopeKey?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normSku == null || it.skuCode == normSku }
            .filter { normScope == null || it.scopeKey == normScope }
            .sortedWith(compareBy({ it.skuCode }, { it.shopCode }))
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun deleteByShopCodeAndSkuCode(shopCode: String, skuCode: String): Boolean {
        val target = findByShopCodeAndSkuCode(shopCode, skuCode) ?: return false
        return deleteById(target.id!!)
    }
}
