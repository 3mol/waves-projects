package cc.miaooo.waves.purchase.repository.jpa

import cc.miaooo.waves.purchase.entity.PurchaseDraftPool
import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import cc.miaooo.waves.purchase.repository.PurchaseDraftPoolRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaPurchaseDraftPoolRepositoryInner : JpaRepository<PurchaseDraftPool, Long> {

    fun findByDraftCode(draftCode: String): PurchaseDraftPool?

    fun findFirstBySupplierCodeAndCurrencyCodeAndStatusOrderByUpdatedAtDesc(
        supplierCode: String,
        currencyCode: String,
        status: PurchaseDraftPoolStatus,
    ): PurchaseDraftPool?

    @Query(
        """
        SELECT COUNT(s) > 0 FROM PurchaseDraftPool p JOIN p.sources s
        WHERE s.sourceType = :sourceType AND s.sourceCode = :sourceCode AND s.skuCode = :skuCode
        """,
    )
    fun existsSource(
        @Param("sourceType") sourceType: String,
        @Param("sourceCode") sourceCode: String,
        @Param("skuCode") skuCode: String,
    ): Boolean

    @Query(
        """
        SELECT DISTINCT p FROM PurchaseDraftPool p JOIN p.sources s
        WHERE p.status = cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus.OPEN
          AND s.sourceType = :sourceType
          AND s.sourceCode = :sourceCode
        """,
    )
    fun findOpenBySource(
        @Param("sourceType") sourceType: String,
        @Param("sourceCode") sourceCode: String,
    ): List<PurchaseDraftPool>

    @Query(
        """
        SELECT p FROM PurchaseDraftPool p
        WHERE (:status = '' OR CAST(p.status AS string) = :status)
          AND (:supplierCode = '' OR p.supplierCode = :supplierCode)
          AND (
            :keyword = ''
            OR LOWER(p.draftCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(p.supplierCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR LOWER(COALESCE(p.convertedPurchaseOrderCode, '')) LIKE LOWER(CONCAT('%', :keyword, '%'))
            OR EXISTS (
                SELECT 1 FROM PurchaseDraftPoolItem i
                WHERE i MEMBER OF p.items
                  AND LOWER(i.skuCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            )
            OR EXISTS (
                SELECT 1 FROM PurchaseDraftPoolSource s
                WHERE s MEMBER OF p.sources
                  AND LOWER(s.sourceCode) LIKE LOWER(CONCAT('%', :keyword, '%'))
            )
          )
        ORDER BY p.updatedAt DESC
        """,
    )
    fun search(
        @Param("status") status: String,
        @Param("supplierCode") supplierCode: String,
        @Param("keyword") keyword: String,
        pageable: Pageable,
    ): Page<PurchaseDraftPool>

    fun countByStatus(status: PurchaseDraftPoolStatus): Long
}

@Repository
@Profile("db")
class JpaPurchaseDraftPoolRepositoryAdapter(
    private val inner: JpaPurchaseDraftPoolRepositoryInner,
) : PurchaseDraftPoolRepository {

    override fun save(entity: PurchaseDraftPool): PurchaseDraftPool = inner.save(entity)
    override fun findById(id: Long): PurchaseDraftPool? = inner.findById(id).orElse(null)
    override fun findAll(): List<PurchaseDraftPool> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<PurchaseDraftPool> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByDraftCode(draftCode: String): PurchaseDraftPool? =
        inner.findByDraftCode(draftCode.trim())

    override fun findOpenBySupplierAndCurrency(supplierCode: String, currencyCode: String): PurchaseDraftPool? =
        inner.findFirstBySupplierCodeAndCurrencyCodeAndStatusOrderByUpdatedAtDesc(
            supplierCode.trim(),
            currencyCode.trim().uppercase(),
            PurchaseDraftPoolStatus.OPEN,
        )

    override fun existsSource(sourceType: String, sourceCode: String, skuCode: String): Boolean =
        inner.existsSource(sourceType.trim(), sourceCode.trim(), skuCode.trim())

    override fun findOpenBySource(sourceType: String, sourceCode: String): List<PurchaseDraftPool> =
        inner.findOpenBySource(sourceType.trim(), sourceCode.trim())

    override fun search(
        status: PurchaseDraftPoolStatus?,
        supplierCode: String?,
        keyword: String?,
        pageable: Pageable,
    ): Page<PurchaseDraftPool> = inner.search(
        status = status?.name.orEmpty(),
        supplierCode = supplierCode?.trim().orEmpty(),
        keyword = keyword?.trim()?.lowercase().orEmpty(),
        pageable = pageable,
    )

    override fun countByStatus(status: PurchaseDraftPoolStatus): Long = inner.countByStatus(status)
}
