package cc.miaooo.waves.inventory.repository

import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.inventory.entity.InboundOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryInboundOrderRepository : InMemoryRepository<InboundOrder>(), InboundOrderRepository {

    override fun findByCode(code: String): InboundOrder? =
        store.values.find { it.inboundOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.inboundOrderCode == code }

    override fun findByStatusIn(
        statuses: List<InboundOrderStatus>,
        pageable: Pageable,
    ): Page<InboundOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: InboundOrderStatus): Long =
        store.values.count { it.status == status }.toLong()

    override fun countBySourceType(sourceType: InboundSourceType): Long =
        store.values.count { it.sourceType == sourceType }.toLong()
}
