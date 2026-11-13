package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.SalesOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySalesOrderRepository : InMemoryRepository<SalesOrder>(), SalesOrderRepository {

    override fun findByCode(code: String): SalesOrder? =
        store.values.find { it.salesOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.salesOrderCode == code }

    /**
     * 「按编码查 + 插入」整体为一个临界区（#23）：existsByCode 后 save 的
     * check-then-act 窗口里，并发同码请求可双双通过检查各自落库。
     * 注意 save 须在锁内调用（虚调用），子类对 save 的覆盖（如测试桩）同样被串行化。
     */
    override fun saveIfAbsent(entity: SalesOrder): SalesOrder = synchronized(store) {
        store.values.find { it.salesOrderCode == entity.salesOrderCode } ?: save(entity)
    }
}
