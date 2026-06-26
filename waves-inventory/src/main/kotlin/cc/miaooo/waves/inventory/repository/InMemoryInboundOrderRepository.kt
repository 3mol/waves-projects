package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InboundOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInboundOrderRepository : InMemoryRepository<InboundOrder>(), InboundOrderRepository {

    override fun findByCode(code: String): InboundOrder? =
        store.values.find { it.inboundOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.inboundOrderCode == code }
}
