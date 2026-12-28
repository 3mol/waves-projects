package cc.miaooo.waves.ordersync.secret.repository

import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig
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
class InMemoryLocalShopSecretConfigRepository : LocalShopSecretConfigRepository {

    private val store = ConcurrentHashMap<Long, LocalShopSecretConfig>()
    private val codeIndex = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong(0)

    override fun save(entity: LocalShopSecretConfig): LocalShopSecretConfig {
        val now = LocalDateTime.now()
        val normalized = normalizeCode(entity.shopCode)
        entity.shopCode = normalized
        val existingId = codeIndex[normalized]
        if (entity.id == null) {
            entity.id = existingId ?: seq.incrementAndGet()
            entity.createdAt = now
        }
        entity.updatedAt = now
        val id = entity.id!!
        store[id] = entity
        codeIndex[normalized] = id
        return entity
    }

    override fun findById(id: Long): LocalShopSecretConfig? = store[id]

    override fun findAll(): List<LocalShopSecretConfig> = store.values.sortedBy { it.shopCode }

    override fun findAll(pageable: Pageable): Page<LocalShopSecretConfig> {
        val all = findAll()
        val from = (pageable.pageNumber * pageable.pageSize).coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        return PageImpl(all.subList(from, to), pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean {
        val removed = store.remove(id) ?: return false
        codeIndex.remove(normalizeCode(removed.shopCode))
        return true
    }

    override fun findByShopCode(shopCode: String): LocalShopSecretConfig? {
        val id = codeIndex[normalizeCode(shopCode)] ?: return null
        return store[id]
    }

    override fun clear() {
        store.clear()
        codeIndex.clear()
        seq.set(0)
    }

    private fun normalizeCode(shopCode: String): String = shopCode.trim().uppercase()
}
