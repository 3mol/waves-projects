package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.OutboundOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryOutboundOrderRepository : InMemoryRepository<OutboundOrder>(), OutboundOrderRepository {

    override fun findByCode(code: String): OutboundOrder? =
        store.values.find { it.outboundOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.outboundOrderCode == code }
}
