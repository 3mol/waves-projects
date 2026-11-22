package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryPurchaseReturnRepository : InMemoryRepository<PurchaseReturn>(), PurchaseReturnRepository {

    override fun findByCode(code: String): PurchaseReturn? =
        store.values.find { it.returnCode == code }

    override fun existsByCode(code: String): Boolean =
        store.values.any { it.returnCode == code }

    override fun findByStatusIn(
        statuses: List<PurchaseReturnStatus>,
        pageable: Pageable,
    ): Page<PurchaseReturn> {
        if (statuses.isEmpty()) return PageImpl(emptyList(), pageable, 0L)
        val matched = store.values.filter { it.status in statuses }
            .sortedByDescending { it.id }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    override fun countByStatus(status: PurchaseReturnStatus): Long =
        store.values.count { it.status == status }.toLong()
}
