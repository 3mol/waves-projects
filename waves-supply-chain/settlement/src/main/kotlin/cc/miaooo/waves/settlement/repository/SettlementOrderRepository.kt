package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.SettlementOrderStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.SettlementOrder

interface SettlementOrderRepository : Repository<SettlementOrder, Long> {

    fun findByCode(code: String): SettlementOrder?

    fun existsByCode(code: String): Boolean

    fun countByStatus(status: SettlementOrderStatus): Long
}
