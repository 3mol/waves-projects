package cc.miaooo.waves.transfer.repository

import cc.miaooo.waves.common.enum.TransferPlanStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.transfer.entity.TransferPlan
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryTransferPlanRepository : InMemoryRepository<TransferPlan>(), TransferPlanRepository {

    override fun findByCode(code: String): TransferPlan? =
        store.values.find { it.transferPlanCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.transferPlanCode == code }

    override fun existsByImportTaskCode(importTaskCode: String): Boolean =
        store.values.any { plan -> plan.batches.any { it.importTaskCode == importTaskCode } }

    override fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan> =
        store.values.filter { it.status in statuses }

    override fun findByStatusIn(statuses: List<TransferPlanStatus>, pageable: Pageable): Page<TransferPlan> {
        val matched = store.values.filter { it.status in statuses }.sortedByDescending { it.id }
        val from = pageable.offset.toInt()
        val to = minOf(from + pageable.pageSize, matched.size)
        val content = if (from >= matched.size) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: TransferPlanStatus): Long =
        store.values.count { it.status == status }.toLong()
}
