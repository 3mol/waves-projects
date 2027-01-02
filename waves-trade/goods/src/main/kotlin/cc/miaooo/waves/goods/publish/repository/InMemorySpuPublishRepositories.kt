package cc.miaooo.waves.goods.publish.repository

import cc.miaooo.waves.common.enum.SpuPublishStatus
import cc.miaooo.waves.goods.publish.entity.SpuChannelListing
import cc.miaooo.waves.goods.publish.entity.SpuPublishLog
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Repository
@Profile("!db")
class InMemorySpuChannelListingRepository : SpuChannelListingRepository {

    private val store = ConcurrentHashMap<Long, SpuChannelListing>()
    private val seq = AtomicLong(1L)

    override fun save(entity: SpuChannelListing): SpuChannelListing {
        if (entity.id == null) {
            entity.id = seq.getAndIncrement()
            entity.prePersist()
        } else {
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): SpuChannelListing? = store[id]

    override fun findAll(): List<SpuChannelListing> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<SpuChannelListing> {
        val all = store.values.sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findBySpuCodeAndShopCode(spuCode: String, shopCode: String): SpuChannelListing? {
        val normSpu = spuCode.trim()
        val normShop = shopCode.trim().uppercase()
        return store.values.firstOrNull { it.spuCode == normSpu && it.shopCode == normShop }
    }

    override fun search(
        shopCode: String?,
        spuCode: String?,
        publishStatus: SpuPublishStatus?,
        pageable: Pageable,
    ): Page<SpuChannelListing> {
        val normShop = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val normSpu = spuCode?.trim()?.takeIf { it.isNotEmpty() }
        val filtered = store.values
            .filter { normShop == null || it.shopCode == normShop }
            .filter { normSpu == null || it.spuCode == normSpu }
            .filter { publishStatus == null || it.publishStatus == publishStatus }
            .sortedByDescending { it.id ?: 0L }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(filtered.size)
        val to = (from + pageable.pageSize).coerceAtMost(filtered.size)
        return PageImpl(filtered.subList(from, to), pageable, filtered.size.toLong())
    }
}

@Repository
@Profile("!db")
class InMemorySpuPublishLogRepository : SpuPublishLogRepository {

    private val store = ConcurrentHashMap<Long, SpuPublishLog>()
    private val seq = AtomicLong(1L)

    override fun save(entity: SpuPublishLog): SpuPublishLog {
        if (entity.id == null) {
            entity.id = seq.getAndIncrement()
            entity.prePersist()
        } else {
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): SpuPublishLog? = store[id]

    override fun findAll(): List<SpuPublishLog> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<SpuPublishLog> {
        val all = store.values.sortedByDescending { it.startedAt }
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null

    override fun findByPublishRequestId(publishRequestId: String): SpuPublishLog? =
        store.values.firstOrNull { it.publishRequestId == publishRequestId.trim() }

    override fun listByListingId(listingId: Long): List<SpuPublishLog> =
        store.values.filter { it.listingId == listingId }.sortedByDescending { it.startedAt }
}
