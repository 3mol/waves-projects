package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.SkuSupplier
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("!db")
class InMemorySkuSupplierRepository : InMemoryRepository<SkuSupplier>(), SkuSupplierRepository {

    override fun findBySkuCodeAndSupplierCode(skuCode: String, supplierCode: String): SkuSupplier? {
        val normSku = skuCode.trim()
        val normSup = supplierCode.trim()
        return store.values.firstOrNull { it.skuCode == normSku && it.supplierCode == normSup }
    }

    override fun listBySkuCode(skuCode: String): List<SkuSupplier> {
        val normSku = skuCode.trim()
        return store.values
            .filter { it.skuCode == normSku }
            .sortedWith(compareByDescending<SkuSupplier> { it.isDefault }.thenByDescending { it.status }.thenByDescending { it.updatedAt })
    }

    override fun listBySupplierCode(supplierCode: String): List<SkuSupplier> {
        val normSup = supplierCode.trim()
        return store.values
            .filter { it.supplierCode == normSup }
            .sortedByDescending { it.updatedAt }
    }

    override fun search(
        skuCode: String?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<SkuSupplier> {
        val normSku = skuCode?.trim().orEmpty()
        val normSup = supplierCode?.trim().orEmpty()
        val normKw = keyword?.trim()?.lowercase().orEmpty()
        val filtered = store.values
            .filter { normSku.isEmpty() || it.skuCode == normSku }
            .filter { normSup.isEmpty() || it.supplierCode == normSup }
            .filter {
                normKw.isEmpty() ||
                    it.skuCode.lowercase().contains(normKw) ||
                    it.supplierCode.lowercase().contains(normKw) ||
                    it.sourceOfferId.lowercase().contains(normKw)
            }
            .sortedWith(compareByDescending<SkuSupplier> { it.isDefault }.thenByDescending { it.updatedAt })
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(from, to), pageable, filtered.size.toLong())
    }
}
