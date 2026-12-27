package cc.miaooo.waves.ordersync.listing.repository

import cc.miaooo.waves.common.enum.SalesStatus
import cc.miaooo.waves.ordersync.listing.entity.LocalGoodsListing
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
class InMemoryLocalGoodsListingRepository : LocalGoodsListingRepository {

    private val store = ConcurrentHashMap<Long, LocalGoodsListing>()
    private val keyIndex = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong(0)

    override fun save(entity: LocalGoodsListing): LocalGoodsListing {
        val now = LocalDateTime.now()
        val key = compositeKey(entity.shopCode, entity.platformSku)
        val existingId = keyIndex[key]
        if (entity.id == null) {
            entity.id = existingId ?: seq.incrementAndGet()
            entity.createdAt = now
        }
        entity.updatedAt = now
        val id = entity.id!!
        store[id] = entity
        keyIndex[key] = id
        return entity
    }

    override fun findById(id: Long): LocalGoodsListing? = store[id]

    override fun findAll(): List<LocalGoodsListing> = store.values.sortedBy { it.id ?: 0L }

    override fun findAll(pageable: Pageable): Page<LocalGoodsListing> {
        val all = findAll()
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean {
        val removed = store.remove(id) ?: return false
        keyIndex.remove(compositeKey(removed.shopCode, removed.platformSku))
        return true
    }

    override fun findByShopCodeAndPlatformSku(shopCode: String, platformSku: String): LocalGoodsListing? {
        val id = keyIndex[compositeKey(shopCode, platformSku)] ?: return null
        return store[id]
    }

    override fun findBySalesStatus(salesStatus: SalesStatus): List<LocalGoodsListing> =
        store.values
            .filter { it.salesStatus == salesStatus }
            .sortedWith(compareBy({ it.shopCode }, { it.platformSku }))

    override fun clear() {
        store.clear()
        keyIndex.clear()
        seq.set(0)
    }

    private fun compositeKey(shopCode: String, platformSku: String): String =
        "${shopCode.trim().uppercase()}:${platformSku.trim()}"
}
