package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.transfer.entity.TransferOrder
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTransferOrderRepository : InMemoryRepository<TransferOrder>(), TransferOrderRepository {

    override fun findByCode(code: String): TransferOrder? =
        store.values.find { it.transferOrderCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.transferOrderCode == code }

    override fun findByStatuses(statuses: List<TransferStatus>): List<TransferOrder> =
        store.values.filter { it.status in statuses }

    override fun findByStatusIn(
        statuses: List<TransferStatus>,
        pageable: Pageable,
    ): Page<TransferOrder> {
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt()
        val to = minOf(from + pageable.pageSize, matched.size)
        val content = if (from >= matched.size) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun findActiveByFulfillmentCode(fulfillmentCode: String): List<TransferOrder> =
        store.values.filter {
            it.fulfillmentCode == fulfillmentCode &&
                it.status !in setOf(TransferStatus.CANCELLED, TransferStatus.COMPLETED)
        }

    override fun findByPlanCode(planCode: String): List<TransferOrder> =
        store.values.filter { it.transferPlanCode == planCode }

    override fun countByStatus(status: TransferStatus): Long =
        store.values.count { it.status == status }.toLong()

    override fun countByStatusAndFulfillmentCodeIsNull(status: TransferStatus): Long =
        store.values.count { it.status == status && it.fulfillmentCode == null }.toLong()
}
