package cc.miaooo.waves.ordersync.report.repository

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.ordersync.report.entity.InventoryReportState
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryReportStateRepository :
    InMemoryRepository<InventoryReportState>(),
    InventoryReportStateRepository {

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): InventoryReportState? =
        store.values.find { it.shopCode == shopCode && it.platformSku == platformSku }

    override fun search(
        shopCode: String?,
        platformSku: String?,
        salesPlatform: SalesPlatform?,
        pageable: Pageable,
    ): Page<InventoryReportState> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normPlatformSku = platformSku?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normPlatformSku == null || it.platformSku == normPlatformSku }
            .filter { salesPlatform == null || it.salesPlatform == salesPlatform }
            .sortedWith(compareBy({ it.shopCode }, { it.platformSku }))
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
