package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.order.entity.FulfillmentOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryFulfillmentOrderRepository : InMemoryRepository<FulfillmentOrder>(), FulfillmentOrderRepository {

    override fun findByCode(code: String): FulfillmentOrder? =
        store.values.find { it.fulfillmentOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.fulfillmentOrderCode == code }

    override fun listBySalesOrderCode(salesOrderCode: String): List<FulfillmentOrder> =
        store.values.filter { it.salesOrderCode == salesOrderCode }.toList()

    override fun findByStatusIn(
        statuses: List<FulfillmentStatus>,
        pageable: Pageable,
    ): Page<FulfillmentOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: FulfillmentStatus): Long =
        store.values.count { it.status == status }.toLong()

    /**
     * 「按编码查 + 插入」整体为一个临界区（#23），语义见 [FulfillmentOrderRepository.saveIfAbsent]。
     */
    override fun saveIfAbsent(entity: FulfillmentOrder): FulfillmentOrder = synchronized(store) {
        store.values.find { it.fulfillmentOrderCode == entity.fulfillmentOrderCode } ?: save(entity)
    }
}
