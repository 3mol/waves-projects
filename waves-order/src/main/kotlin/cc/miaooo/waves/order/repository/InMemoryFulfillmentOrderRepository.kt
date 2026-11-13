package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.FulfillmentOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryFulfillmentOrderRepository : InMemoryRepository<FulfillmentOrder>(), FulfillmentOrderRepository {

    override fun findByCode(code: String): FulfillmentOrder? =
        store.values.find { it.fulfillmentOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.fulfillmentOrderCode == code }

    override fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder> =
        store.values.filter { it.salesOrderCode == salesOrderCode }.toList()

    /**
     * 「按编码查 + 插入」整体为一个临界区（#23），语义见 [FulfillmentOrderRepository.saveIfAbsent]。
     */
    override fun saveIfAbsent(entity: FulfillmentOrder): FulfillmentOrder = synchronized(store) {
        store.values.find { it.fulfillmentOrderCode == entity.fulfillmentOrderCode } ?: save(entity)
    }
}
