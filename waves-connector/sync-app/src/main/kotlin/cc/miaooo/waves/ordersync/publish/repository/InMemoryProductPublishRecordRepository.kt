package cc.miaooo.waves.ordersync.publish.repository

import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
import cc.miaooo.waves.ordersync.publish.entity.ProductPublishRecord
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("!db")
class InMemoryProductPublishRecordRepository : ProductPublishRecordRepository {

    private val store = ConcurrentHashMap<Long, ProductPublishRecord>()
    private val seq = AtomicLong(1L)

    override fun save(entity: ProductPublishRecord): ProductPublishRecord {
        if (entity.id == null) {
            entity.id = seq.getAndIncrement()
            entity.prePersist()
        } else {
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): ProductPublishRecord? = store[id]

    override fun findAll(): List<ProductPublishRecord> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<ProductPublishRecord> {
        val all = store.values.sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findByPublishRequestId(publishRequestId: String): ProductPublishRecord? =
        store.values.firstOrNull { it.publishRequestId == publishRequestId.trim() }

    override fun search(
        shopCode: String?,
        spuCode: String?,
        status: ProductPublishRecordStatus?,
        pageable: Pageable,
    ): Page<ProductPublishRecord> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSpu = spuCode?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normSpu == null || it.spuCode == normSpu }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(from, to), pageable, filtered.size.toLong())
    }
}
