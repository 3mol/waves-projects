package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.SkuSupplier
import cc.miaooo.waves.purchase.repository.SkuSupplierRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaSkuSupplierRepositoryInner : JpaRepository<SkuSupplier, Long> {
    fun findBySkuCodeAndSupplierCode(skuCode: String, supplierCode: String): SkuSupplier?
    fun findBySkuCodeOrderByIsDefaultDescStatusDescUpdatedAtDesc(skuCode: String): List<SkuSupplier>
    fun findBySupplierCodeOrderByUpdatedAtDesc(supplierCode: String): List<SkuSupplier>

    @Query(
        """
        SELECT s FROM SkuSupplier s
        WHERE (:skuCode = '' OR s.skuCode = :skuCode)
          AND (:supplierCode = '' OR s.supplierCode = :supplierCode)
          AND (
            :keyword = ''
            OR LOWER(s.skuCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(s.supplierCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(s.sourceOfferId) LIKE LOWER(CONCAT('%', :keyword, '%'))
          )
        ORDER BY s.isDefault DESC, s.updatedAt DESC
        """,
    )
    fun search(
        @Param("skuCode") skuCode: String,
        @Param("supplierCode") supplierCode: String,
        @Param("keyword") keyword: String,
        pageable: Pageable,
    ): Page<SkuSupplier>
}

@Repository
@Profile("db")
class JpaSkuSupplierRepositoryAdapter(
    private val inner: JpaSkuSupplierRepositoryInner,
) : SkuSupplierRepository {

    override fun save(entity: SkuSupplier): SkuSupplier = inner.save(entity)
    override fun findById(id: Long): SkuSupplier? = inner.findById(id).orElse(null)
    override fun findAll(): List<SkuSupplier> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<SkuSupplier> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findBySkuCodeAndSupplierCode(skuCode: String, supplierCode: String): SkuSupplier? =
        inner.findBySkuCodeAndSupplierCode(skuCode.trim(), supplierCode.trim())

    override fun listBySkuCode(skuCode: String): List<SkuSupplier> =
        inner.findBySkuCodeOrderByIsDefaultDescStatusDescUpdatedAtDesc(skuCode.trim())

    override fun listBySupplierCode(supplierCode: String): List<SkuSupplier> =
        inner.findBySupplierCodeOrderByUpdatedAtDesc(supplierCode.trim())

    override fun search(
        skuCode: String?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<SkuSupplier> = inner.search(
        skuCode = skuCode?.trim().orEmpty(),
        supplierCode = supplierCode?.trim().orEmpty(),
        keyword = keyword?.trim()?.lowercase().orEmpty(),
        pageable = pageable,
    )
}
