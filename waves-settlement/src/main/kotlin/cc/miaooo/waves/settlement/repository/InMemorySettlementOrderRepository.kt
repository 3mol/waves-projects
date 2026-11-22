package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.settlement.entity.SettlementOrder
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySettlementOrderRepository : InMemoryRepository<SettlementOrder>(), SettlementOrderRepository {

    override fun findByCode(code: String): SettlementOrder? =
        store.values.find { it.settlementOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.settlementOrderCode == code }

    override fun countByStatus(status: SettlementOrderStatus): Long =
        store.values.count { it.status == status }.toLong()
}
