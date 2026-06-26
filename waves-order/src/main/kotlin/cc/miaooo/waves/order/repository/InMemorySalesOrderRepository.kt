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
}
