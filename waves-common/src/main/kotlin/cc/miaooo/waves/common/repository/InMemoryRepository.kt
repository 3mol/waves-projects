package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

abstract class InMemoryRepository<T : BaseEntity> : Repository<T, Long> {

    protected val store = ConcurrentHashMap<Long, T>()
    private val idGenerator = AtomicLong(1)

    override fun save(entity: T): T {
        if (entity.id == null) {
            entity.id = idGenerator.getAndIncrement()
            // 与 db profile 的 @PrePersist 同一时点、同一逻辑——不再各自维护时间戳（#23）
            entity.prePersist()
        } else {
            // 与 db profile 的 @PreUpdate 同一时点、同一逻辑
            entity.preUpdate()
        }
        store[entity.id!!] = entity
        return entity
    }

    override fun findById(id: Long): T? = store[id]

    override fun findAll(): List<T> = store.values.toList()

    override fun findAll(pageable: Pageable): Page<T> {
        val all = store.values.toList()
        val from = pageable.offset.toInt().coerceAtMost(all.size)
        val to = (from + pageable.pageSize).coerceAtMost(all.size)
        val content = if (from >= to) emptyList() else all.subList(from, to)
        return PageImpl(content, pageable, all.size.toLong())
    }

    override fun deleteById(id: Long): Boolean = store.remove(id) != null
}
