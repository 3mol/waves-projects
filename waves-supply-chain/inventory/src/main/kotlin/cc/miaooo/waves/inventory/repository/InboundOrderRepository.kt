package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.inventory.entity.InboundOrder
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface InboundOrderRepository : Repository<InboundOrder, Long> {

    fun findByCode(code: String): InboundOrder?

    fun existsByCode(code: String): Boolean

    fun findByStatusIn(statuses: List<InboundOrderStatus>, pageable: Pageable): Page<InboundOrder>

    fun countByStatus(status: InboundOrderStatus): Long

    fun countBySourceType(sourceType: InboundSourceType): Long
}
