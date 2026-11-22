package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.OutboundOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface OutboundOrderRepository : Repository<OutboundOrder, Long> {

    fun findByCode(code: String): OutboundOrder?

    fun existsByCode(code: String): Boolean

    fun findByStatusIn(statuses: List<OutboundOrderStatus>, pageable: Pageable): Page<OutboundOrder>

    fun countByStatus(status: OutboundOrderStatus): Long
}
