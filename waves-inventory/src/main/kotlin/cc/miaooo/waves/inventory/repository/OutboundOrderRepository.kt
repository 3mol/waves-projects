package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.OutboundOrder

interface OutboundOrderRepository : Repository<OutboundOrder, Long> {

    fun findByCode(code: String): OutboundOrder?

    fun existsByCode(code: String): Boolean
}
