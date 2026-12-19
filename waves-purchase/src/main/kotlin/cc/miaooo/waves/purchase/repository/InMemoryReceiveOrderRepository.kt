package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryReceiveOrderRepository : InMemoryRepository<ReceiveOrder>(), ReceiveOrderRepository {

    override fun findByCode(code: String): ReceiveOrder? =
        store.values.find { it.receiveOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.receiveOrderCode == code }

    override fun findByStatusIn(
        statuses: List<ReceiveOrderStatus>,
        pageable: Pageable,
    ): Page<ReceiveOrder> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: ReceiveOrderStatus): Long =
        store.values.count { it.status == status }.toLong()

    override fun findConfirmedByPurchaseOrderCodes(purchaseOrderCodes: Collection<String>): List<ReceiveOrder> {
        if (purchaseOrderCodes.isEmpty()) return emptyList()
        return store.values
            .filter { it.status == ReceiveOrderStatus.CONFIRMED }
            .filter { ro -> ro.items.any { it.purchaseOrderCode in purchaseOrderCodes } }
            .sortedBy { it.id }
    }
}
