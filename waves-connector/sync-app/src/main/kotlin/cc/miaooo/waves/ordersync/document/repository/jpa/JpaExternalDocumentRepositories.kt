package cc.miaooo.waves.ordersync.document.repository.jpa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import cc.miaooo.waves.ordersync.document.repository.ExternalOrderDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.ExternalProductSkuIndexRepository
import jakarta.persistence.criteria.Predicate
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

private val DEFAULT_DOCUMENT_SORT: Sort = Sort.by(
    Sort.Order.desc("lastFetchedAt"),
    Sort.Order.desc("id"),
)

private fun withDefaultSort(pageable: Pageable): Pageable = when {
    pageable.sort.isSorted -> pageable
    pageable.isPaged -> PageRequest.of(pageable.pageNumber, pageable.pageSize, DEFAULT_DOCUMENT_SORT)
    else -> Pageable.unpaged(DEFAULT_DOCUMENT_SORT)
}

interface JpaExternalOrderDocumentInner :
    JpaRepository<ExternalOrderDocument, Long>,
    JpaSpecificationExecutor<ExternalOrderDocument> {
    fun findByShopCodeAndExternalOrderId(shopCode: String, externalOrderId: String): ExternalOrderDocument?
}

interface JpaExternalProductDocumentInner :
    JpaRepository<ExternalProductDocument, Long>,
    JpaSpecificationExecutor<ExternalProductDocument> {
    fun findByShopCodeAndExternalProductId(shopCode: String, externalProductId: String): ExternalProductDocument?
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
    ): Page<ExternalOrderDocument> {
        val normalizedShopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normalizedOrderId = externalOrderId?.trim()?.takeIf { it.isNotEmpty() }
        val spec = Specification<ExternalOrderDocument> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            normalizedShopCode?.let { predicates.add(cb.equal(root.get<String>("shopCode"), it)) }
            salesPlatform?.let { predicates.add(cb.equal(root.get<SalesPlatform>("salesPlatform"), it)) }
            status?.let { predicates.add(cb.equal(root.get<DocumentProjectionStatus>("projectionStatus"), it)) }
            normalizedOrderId?.let { predicates.add(cb.equal(root.get<String>("externalOrderId"), it)) }
            fetchedFrom?.let { predicates.add(cb.greaterThanOrEqualTo(root.get<LocalDateTime>("lastFetchedAt"), it)) }
            fetchedTo?.let { predicates.add(cb.lessThanOrEqualTo(root.get<LocalDateTime>("lastFetchedAt"), it)) }
            cb.and(*predicates.toTypedArray())
        }
        return inner.findAll(spec, withDefaultSort(pageable))
    }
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
    ): Page<ExternalProductDocument> {
        val normalizedShopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normalizedProductId = externalProductId?.trim()?.takeIf { it.isNotEmpty() }
        val spec = Specification<ExternalProductDocument> { root, _, cb ->
            val predicates = mutableListOf<Predicate>()
            normalizedShopCode?.let { predicates.add(cb.equal(root.get<String>("shopCode"), it)) }
            salesPlatform?.let { predicates.add(cb.equal(root.get<SalesPlatform>("salesPlatform"), it)) }
            status?.let { predicates.add(cb.equal(root.get<DocumentProjectionStatus>("projectionStatus"), it)) }
            normalizedProductId?.let { predicates.add(cb.equal(root.get<String>("externalProductId"), it)) }
            fetchedFrom?.let { predicates.add(cb.greaterThanOrEqualTo(root.get<LocalDateTime>("lastFetchedAt"), it)) }
            fetchedTo?.let { predicates.add(cb.lessThanOrEqualTo(root.get<LocalDateTime>("lastFetchedAt"), it)) }
            cb.and(*predicates.toTypedArray())
        }
        return inner.findAll(spec, withDefaultSort(pageable))
    }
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
