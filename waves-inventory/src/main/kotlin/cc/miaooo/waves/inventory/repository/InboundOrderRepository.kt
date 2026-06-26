package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InboundOrder

interface InboundOrderRepository : Repository<InboundOrder, Long> {

    fun findByCode(code: String): InboundOrder?

    fun existsByCode(code: String): Boolean
}
