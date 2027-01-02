package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.SkuSupplier
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface SkuSupplierRepository : Repository<SkuSupplier, Long> {
    fun findBySkuCodeAndSupplierCode(skuCode: String, supplierCode: String): SkuSupplier?
    fun listBySkuCode(skuCode: String): List<SkuSupplier>
    fun listBySupplierCode(supplierCode: String): List<SkuSupplier>
    fun search(
        skuCode: String?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<SkuSupplier>
}
