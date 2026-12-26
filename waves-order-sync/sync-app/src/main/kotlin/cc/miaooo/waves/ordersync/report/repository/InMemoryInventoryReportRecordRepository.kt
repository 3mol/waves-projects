package cc.miaooo.waves.ordersync.report.repository

import cc.miaooo.waves.common.enum.InventoryReportStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.ordersync.report.entity.InventoryReportRecord
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInventoryReportRecordRepository :
    InMemoryRepository<InventoryReportRecord>(),
    InventoryReportRecordRepository {

    override fun findByReportRequestId(reportRequestId: String): InventoryReportRecord? =
        store.values.find { it.reportRequestId == reportRequestId }

    override fun search(
        shopCode: String?,
        platformSku: String?,
        status: InventoryReportStatus?,
        pageable: Pageable,
    ): Page<InventoryReportRecord> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normPlatformSku = platformSku?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normPlatformSku == null || it.platformSku == normPlatformSku }
            .filter { status == null || it.status == status }
            .sortedWith(compareByDescending<InventoryReportRecord> { it.createdAt }.thenByDescending { it.id ?: 0L })
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }
}
