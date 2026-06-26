package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryReceiveOrderRepository : InMemoryRepository<ReceiveOrder>(), ReceiveOrderRepository {

    override fun findByCode(code: String): ReceiveOrder? =
        store.values.find { it.receiveOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.receiveOrderCode == code }
}
