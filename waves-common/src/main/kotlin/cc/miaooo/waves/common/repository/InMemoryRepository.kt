package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

abstract class InMemoryRepository<T : BaseEntity> : Repository<T, Long> {

    protected val store = ConcurrentHashMap<Long, T>()
    private val idGenerator = AtomicLong(1)

    override fun save(entity: T): T {
        if (entity.id == null) {
            entity.id = idGenerator.getAndIncrement()
        } else {
            entity.updatedAt = LocalDateTime.now()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): T? = store[id]

    override fun findAll(): List<T> = store.values.toList()

    override fun deleteById(id: Long): Boolean = store.remove(id) != null
}
