package cc.miaooo.waves.ordersync.cursor.repository.jpa

import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import cc.miaooo.waves.ordersync.cursor.repository.OrderSyncCursorRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaOrderSyncCursorRepositoryInner : JpaRepository<OrderSyncCursor, Long> {
    fun findByAdapterKey(adapterKey: String): OrderSyncCursor?
}

@Repository
@Profile("db")
class JpaOrderSyncCursorRepositoryAdapter(
    private val inner: JpaOrderSyncCursorRepositoryInner,
) : OrderSyncCursorRepository {

    override fun save(entity: OrderSyncCursor): OrderSyncCursor = inner.save(entity)
    override fun findById(id: Long): OrderSyncCursor? = inner.findById(id).orElse(null)
    override fun findAll(): List<OrderSyncCursor> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<OrderSyncCursor> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByAdapterKey(adapterKey: String): OrderSyncCursor? =
        inner.findByAdapterKey(adapterKey)
}
