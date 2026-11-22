package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.OutboundOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryOutboundOrderRepository : InMemoryRepository<OutboundOrder>(), OutboundOrderRepository {

    override fun findByCode(code: String): OutboundOrder? =
        store.values.find { it.outboundOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.outboundOrderCode == code }

    override fun findByStatusIn(
        statuses: List<OutboundOrderStatus>,
        pageable: Pageable,
    ): Page<OutboundOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: OutboundOrderStatus): Long =
        store.values.count { it.status == status }.toLong()
}
