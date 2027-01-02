package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseDraftPool
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PurchaseDraftPoolRepository : Repository<PurchaseDraftPool, Long> {

    fun findByDraftCode(draftCode: String): PurchaseDraftPool?

    fun findOpenBySupplierAndCurrency(supplierCode: String, currencyCode: String): PurchaseDraftPool?

    fun existsSource(sourceType: String, sourceCode: String, skuCode: String): Boolean

    fun findOpenBySource(sourceType: String, sourceCode: String): List<PurchaseDraftPool>

    fun search(
        status: PurchaseDraftPoolStatus?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<PurchaseDraftPool>

    fun countByStatus(status: PurchaseDraftPoolStatus): Long
}
