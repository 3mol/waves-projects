package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.Inventory
import cc.miaooo.waves.inventory.repository.InventoryRepository
import jakarta.persistence.LockModeType
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.stereotype.Repository

interface JpaInventoryRepositoryInner : JpaRepository<Inventory, Long> {
    /**
     * 悲观行锁（SELECT ... FOR UPDATE，#23）。
     *
     * InventoryService 的 synchronized(inv) 只在 in-memory 下成立（仓储返回同一引用）；
     * db 下每个 @Transactional 事务各持一份实体实例，锁的是不同对象，互斥完全失效。
     * 加 PESSIMISTIC_WRITE 后：事务 A 走到 findByKey 即持有该行锁，事务 B 的
     * findByKey 阻塞直至 A 提交——service 代码不变的承诺在并发正确性上重新成立。
     * in-memory 不经过本实现，synchronized 语义照旧。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByWarehouseCodeAndSkuCode(warehouseCode: String, skuCode: String): Inventory?

    fun findByWarehouseCode(warehouseCode: String): List<Inventory>
    fun findBySkuCode(skuCode: String): List<Inventory>
}

@Repository
@Profile("db")
class JpaInventoryRepositoryAdapter(
    private val inner: JpaInventoryRepositoryInner,
) : InventoryRepository {

    override fun findByKey(warehouseCode: String, skuCode: String): Inventory? =
        inner.findByWarehouseCodeAndSkuCode(warehouseCode, skuCode)

    override fun save(inventory: Inventory): Inventory = inner.save(inventory)

    override fun listByWarehouse(warehouseCode: String): List<Inventory> =
        inner.findByWarehouseCode(warehouseCode)

    override fun listBySku(skuCode: String): List<Inventory> = inner.findBySkuCode(skuCode)

    override fun findAll(): List<Inventory> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<Inventory> = inner.findAll(pageable)
}
