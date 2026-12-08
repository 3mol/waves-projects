package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.LogicalInventoryFlow
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryLogicalInventoryFlowRepository :
    InMemoryRepository<LogicalInventoryFlow>(),
    LogicalInventoryFlowRepository {

    override fun search(shopCode: String?, skuCode: String?, pageable: Pageable): Page<LogicalInventoryFlow> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSku = skuCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normSku == null || it.skuCode == normSku }
            .sortedWith(compareByDescending<LogicalInventoryFlow> { it.createdAt }.thenByDescending { it.id ?: 0L })
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
