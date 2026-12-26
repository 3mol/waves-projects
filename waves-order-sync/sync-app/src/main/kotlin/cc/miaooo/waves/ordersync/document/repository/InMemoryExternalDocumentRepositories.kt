package cc.miaooo.waves.ordersync.document.repository

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import cc.miaooo.waves.ordersync.document.entity.ExternalOrderDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductDocument
import cc.miaooo.waves.ordersync.document.entity.ExternalProductSkuIndex
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("!db")
class InMemoryExternalOrderDocumentRepository : ExternalOrderDocumentRepository {
    private val store = ConcurrentHashMap<Long, ExternalOrderDocument>()
    private val keyIndex = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong(0)

    override fun save(entity: ExternalOrderDocument): ExternalOrderDocument {
        val now = LocalDateTime.now()
        val key = "${entity.shopCode.trim().uppercase()}:${entity.externalOrderId.trim()}"
        if (entity.id == null) {
            entity.id = keyIndex[key] ?: seq.incrementAndGet()
            entity.createdAt = now
        }
        entity.updatedAt = now
        val id = entity.id!!
        store[id] = entity
        keyIndex[key] = id
        return entity
    }

    override fun findById(id: Long): ExternalOrderDocument? = store[id]
    override fun findAll(): List<ExternalOrderDocument> = store.values.sortedByDescending { it.id ?: 0L }
    override fun findAll(pageable: Pageable): Page<ExternalOrderDocument> = paginate(findAll(), pageable)
    override fun deleteById(id: Long): Boolean {
        val removed = store.remove(id) ?: return false
        keyIndex.remove("${removed.shopCode.trim().uppercase()}:${removed.externalOrderId.trim()}")
        return true
    }

    override fun findByShopCodeAndExternalOrderId(shopCode: String, externalOrderId: String): ExternalOrderDocument? =
        keyIndex["${shopCode.trim().uppercase()}:${externalOrderId.trim()}"]?.let { store[it] }

    override fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalOrderId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalOrderDocument> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normExtId = externalOrderId?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { salesPlatform == null || it.salesPlatform == salesPlatform }
            .filter { status == null || it.projectionStatus == status }
            .filter { normExtId == null || it.externalOrderId == normExtId }
            .filter { fetchedFrom == null || !it.lastFetchedAt.isBefore(fetchedFrom) }
            .filter { fetchedTo == null || !it.lastFetchedAt.isAfter(fetchedTo) }
            .sortedByDescending { it.lastFetchedAt }
        return paginate(filtered, pageable)
    }
}

@Repository
@Profile("!db")
class InMemoryExternalProductDocumentRepository : ExternalProductDocumentRepository {
    private val store = ConcurrentHashMap<Long, ExternalProductDocument>()
    private val keyIndex = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong(0)

    override fun save(entity: ExternalProductDocument): ExternalProductDocument {
        val now = LocalDateTime.now()
        val key = "${entity.shopCode.trim().uppercase()}:${entity.externalProductId.trim()}"
        if (entity.id == null) {
            entity.id = keyIndex[key] ?: seq.incrementAndGet()
            entity.createdAt = now
        }
        entity.updatedAt = now
        val id = entity.id!!
        store[id] = entity
        keyIndex[key] = id
        return entity
    }

    override fun findById(id: Long): ExternalProductDocument? = store[id]
    override fun findAll(): List<ExternalProductDocument> = store.values.sortedByDescending { it.id ?: 0L }
    override fun findAll(pageable: Pageable): Page<ExternalProductDocument> = paginate(findAll(), pageable)
    override fun deleteById(id: Long): Boolean {
        val removed = store.remove(id) ?: return false
        keyIndex.remove("${removed.shopCode.trim().uppercase()}:${removed.externalProductId.trim()}")
        return true
    }

    override fun findByShopCodeAndExternalProductId(shopCode: String, externalProductId: String): ExternalProductDocument? =
        keyIndex["${shopCode.trim().uppercase()}:${externalProductId.trim()}"]?.let { store[it] }

    override fun search(
        shopCode: String?,
        salesPlatform: SalesPlatform?,
        status: DocumentProjectionStatus?,
        externalProductId: String?,
        fetchedFrom: LocalDateTime?,
        fetchedTo: LocalDateTime?,
        pageable: Pageable,
    ): Page<ExternalProductDocument> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normExtId = externalProductId?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { salesPlatform == null || it.salesPlatform == salesPlatform }
            .filter { status == null || it.projectionStatus == status }
            .filter { normExtId == null || it.externalProductId == normExtId }
            .filter { fetchedFrom == null || !it.lastFetchedAt.isBefore(fetchedFrom) }
            .filter { fetchedTo == null || !it.lastFetchedAt.isAfter(fetchedTo) }
            .sortedByDescending { it.lastFetchedAt }
        return paginate(filtered, pageable)
    }
}

@Repository
@Profile("!db")
class InMemoryExternalProductSkuIndexRepository : ExternalProductSkuIndexRepository {
    private val store = ConcurrentHashMap<Long, ExternalProductSkuIndex>()
    private val keyIndex = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong(0)

    override fun save(entity: ExternalProductSkuIndex): ExternalProductSkuIndex {
        val now = LocalDateTime.now()
        val key = "${entity.shopCode.trim().uppercase()}:${entity.platformSku.trim()}"
        if (entity.id == null) {
            entity.id = keyIndex[key] ?: seq.incrementAndGet()
            entity.createdAt = now
        }
        entity.updatedAt = now
        val id = entity.id!!
        store[id] = entity
        keyIndex[key] = id
        return entity
    }

    override fun findById(id: Long): ExternalProductSkuIndex? = store[id]
    override fun findAll(): List<ExternalProductSkuIndex> = store.values.sortedBy { it.id ?: 0L }
    override fun findAll(pageable: Pageable): Page<ExternalProductSkuIndex> = paginate(findAll(), pageable)
    override fun deleteById(id: Long): Boolean {
        val removed = store.remove(id) ?: return false
        keyIndex.remove("${removed.shopCode.trim().uppercase()}:${removed.platformSku.trim()}")
        return true
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): ExternalProductSkuIndex? =
        keyIndex["${shopCode.trim().uppercase()}:${platformSku.trim()}"]?.let { store[it] }
}

private fun <T> paginate(list: List<T>, pageable: Pageable): Page<T> {
    val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(list.size)
    val to = (from + pageable.pageSize).coerceAtMost(list.size)
    return PageImpl(list.subList(from, to), pageable, list.size.toLong())
}
