package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryReconciliationStatementRepository :
    InMemoryRepository<ReconciliationStatement>(),
    ReconciliationStatementRepository {

    override fun findByCode(statementCode: String): ReconciliationStatement? =
        store.values.find { it.statementCode == statementCode }

    override fun findActiveBySettlementOrderCode(settlementOrderCode: String): ReconciliationStatement? =
        store.values.find {
            it.settlementOrderCode == settlementOrderCode && it.status != ReconciliationStatus.CANCELLED
        }

    override fun search(
        counterpartyCode: String?,
        settlementOrderCode: String?,
        status: ReconciliationStatus?,
        pageable: Pageable,
    ): Page<ReconciliationStatement> {
        val normCp = counterpartyCode?.trim()?.takeIf { it.isNotEmpty() }
        val normOrder = settlementOrderCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { normCp == null || it.counterpartyCode == normCp }
            .filter { normOrder == null || it.settlementOrderCode == normOrder }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
