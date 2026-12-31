package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface ReconciliationStatementRepository : Repository<ReconciliationStatement, Long> {
    fun findByCode(statementCode: String): ReconciliationStatement?
    fun findActiveBySettlementOrderCode(settlementOrderCode: String): ReconciliationStatement?
    fun search(
        counterpartyCode: String?,
        settlementOrderCode: String?,
        status: ReconciliationStatus?,
        pageable: Pageable,
    ): Page<ReconciliationStatement>
}
