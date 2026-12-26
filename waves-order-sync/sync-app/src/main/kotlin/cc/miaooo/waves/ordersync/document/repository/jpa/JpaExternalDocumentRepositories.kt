package cc.miaooo.waves.ordersync.document.repository.jpa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.ExternalOrderDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductSkuIndexRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

interface JpaExternalOrderDocumentInner : JpaRepository<ExternalOrderDocument, Long> {
    fun findByShopCodeAndExternalOrderId(shopCode: String, externalOrderId: String): ExternalOrderDocument?

    @Query(
        """
        SELECT d FROM ExternalOrderDocument d
        WHERE (:shopCode IS NULL OR d.shopCode = :shopCode)
          AND (:salesPlatform IS NULL OR d.salesPlatform = :salesPlatform)
          AND (:status IS NULL OR d.projectionStatus = :status)
          AND (:externalOrderId IS NULL OR d.externalOrderId = :externalOrderId)
          AND (:fetchedFrom IS NULL OR d.lastFetchedAt >= :fetchedFrom)
          AND (:fetchedTo IS NULL OR d.lastFetchedAt <= :fetchedTo)
        ORDER BY d.lastFetchedAt DESC, d.id DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("salesPlatform") salesPlatform: SalesPlatform?,
        @Param("status") status: DocumentProjectionStatus?,
        @Param("externalOrderId") externalOrderId: String?,
        @Param("fetchedFrom") fetchedFrom: LocalDateTime?,
        @Param("fetchedTo") fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalOrderDocument>
}

interface JpaExternalProductDocumentInner : JpaRepository<ExternalProductDocument, Long> {
    fun findByShopCodeAndExternalProductId(shopCode: String, externalProductId: String): ExternalProductDocument?

    @Query(
        """
        SELECT d FROM ExternalProductDocument d
        WHERE (:shopCode IS NULL OR d.shopCode = :shopCode)
          AND (:salesPlatform IS NULL OR d.salesPlatform = :salesPlatform)
          AND (:status IS NULL OR d.projectionStatus = :status)
          AND (:externalProductId IS NULL OR d.externalProductId = :externalProductId)
          AND (:fetchedFrom IS NULL OR d.lastFetchedAt >= :fetchedFrom)
          AND (:fetchedTo IS NULL OR d.lastFetchedAt <= :fetchedTo)
        ORDER BY d.lastFetchedAt DESC, d.id DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("salesPlatform") salesPlatform: SalesPlatform?,
        @Param("status") status: DocumentProjectionStatus?,
        @Param("externalProductId") externalProductId: String?,
        @Param("fetchedFrom") fetchedFrom: LocalDateTime?,
        @Param("fetchedTo") fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalProductDocument>
}

interface JpaExternalProductSkuIndexInner : JpaRepository<ExternalProductSkuIndex, Long> {
    fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): ExternalProductSkuIndex?
}

@Repository
@Profile("db")
class JpaExternalOrderDocumentRepositoryAdapter(
    private val inner: JpaExternalOrderDocumentInner,
) : ExternalOrderDocumentRepository {
    override fun save(entity: ExternalOrderDocument): ExternalOrderDocument = inner.save(entity)
    override fun findById(id: Long): ExternalOrderDocument? = inner.findById(id).orElse(null)
    override fun findAll(): List<ExternalOrderDocument> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ExternalOrderDocument> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByShopCodeAndExternalOrderId(shopCode: String, externalOrderId: String): ExternalOrderDocument? =
        inner.findByShopCodeAndExternalOrderId(shopCode.trim().uppercase(), externalOrderId.trim())
    override fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalOrderId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalOrderDocument> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        salesPlatform,
        status,
        externalOrderId?.trim()?.takeIf { it.isNotEmpty() },
        fetchedFrom,
        fetchedTo,
        pageable,
    )
}

@Repository
@Profile("db")
class JpaExternalProductDocumentRepositoryAdapter(
    private val inner: JpaExternalProductDocumentInner,
) : ExternalProductDocumentRepository {
    override fun save(entity: ExternalProductDocument): ExternalProductDocument = inner.save(entity)
    override fun findById(id: Long): ExternalProductDocument? = inner.findById(id).orElse(null)
    override fun findAll(): List<ExternalProductDocument> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ExternalProductDocument> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByShopCodeAndExternalProductId(shopCode: String, externalProductId: String): ExternalProductDocument? =
        inner.findByShopCodeAndExternalProductId(shopCode.trim().uppercase(), externalProductId.trim())
    override fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalProductId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalProductDocument> = inner.search(
        shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        salesPlatform,
        status,
        externalProductId?.trim()?.takeIf { it.isNotEmpty() },
        fetchedFrom,
        fetchedTo,
        pageable,
    )
}

@Repository
@Profile("db")
class JpaExternalProductSkuIndexRepositoryAdapter(
    private val inner: JpaExternalProductSkuIndexInner,
) : ExternalProductSkuIndexRepository {
    override fun save(entity: ExternalProductSkuIndex): ExternalProductSkuIndex = inner.save(entity)
    override fun findById(id: Long): ExternalProductSkuIndex? = inner.findById(id).orElse(null)
    override fun findAll(): List<ExternalProductSkuIndex> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ExternalProductSkuIndex> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }
    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): ExternalProductSkuIndex? =
        inner.findByShopCodeAndPlatformSku(shopCode.trim().uppercase(), platformSku.trim())
}
