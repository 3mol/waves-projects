package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchaseDraftPool
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("!db")
class InMemoryPurchaseDraftPoolRepository :
    InMemoryRepository<PurchaseDraftPool>(),
    PurchaseDraftPoolRepository {

    override fun findByDraftCode(draftCode: String): PurchaseDraftPool? {
        val norm = draftCode.trim()
        return store.values.firstOrNull { it.draftCode == norm }
    }

    override fun findOpenBySupplierAndCurrency(supplierCode: String, currencyCode: String): PurchaseDraftPool? {
        val normSup = supplierCode.trim()
        val normCur = currencyCode.trim().uppercase()
        return store.values
            .filter {
                it.status == PurchaseDraftPoolStatus.OPEN &&
                    it.supplierCode == normSup &&
                    it.currencyCode.equals(normCur, ignoreCase = true)
            }
            .maxByOrNull { it.updatedAt }
    }

    override fun existsSource(sourceType: String, sourceCode: String, skuCode: String): Boolean {
        val normType = sourceType.trim()
        val normCode = sourceCode.trim()
        val normSku = skuCode.trim()
        return store.values.any { pool ->
            pool.sources.any {
                it.sourceType == normType &&
                    it.sourceCode == normCode &&
                    it.skuCode == normSku
            }
        }
    }

    override fun findOpenBySource(sourceType: String, sourceCode: String): List<PurchaseDraftPool> {
        val normType = sourceType.trim()
        val normCode = sourceCode.trim()
        return store.values.filter { pool ->
            pool.status == PurchaseDraftPoolStatus.OPEN &&
                pool.sources.any { it.sourceType == normType && it.sourceCode == normCode }
        }
    }

    override fun search(
        status: PurchaseDraftPoolStatus?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<PurchaseDraftPool> {
        val normSup = supplierCode?.trim().orEmpty()
        val normKw = keyword?.trim()?.lowercase().orEmpty()
        val filtered = store.values
            .filter { status == null || it.status == status }
            .filter { normSup.isEmpty() || it.supplierCode == normSup }
            .filter {
                normKw.isEmpty() ||
                    it.draftCode.lowercase().contains(normKw) ||
                    it.supplierCode.lowercase().contains(normKw) ||
                    (it.convertedPurchaseOrderCode?.lowercase()?.contains(normKw) == true) ||
                    it.items.any { item -> item.skuCode.lowercase().contains(normKw) } ||
                    it.sources.any { src -> src.sourceCode.lowercase().contains(normKw) }
            }
            .sortedByDescending { it.updatedAt }
        val start = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val end = (start + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(start, end), pageable, filtered.size.toLong())
    }

    override fun countByStatus(status: PurchaseDraftPoolStatus): Long =
        store.values.count { it.status == status }.toLong()
}
