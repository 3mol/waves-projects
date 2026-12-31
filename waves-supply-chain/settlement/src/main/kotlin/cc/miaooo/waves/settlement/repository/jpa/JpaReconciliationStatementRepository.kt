package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.ReconciliationStatus
import cc.miaooo.waves.settlement.entity.ReconciliationStatement
import cc.miaooo.waves.settlement.repository.ReconciliationStatementRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaReconciliationStatementRepositoryInner : JpaRepository<ReconciliationStatement, Long> {
    fun findByStatementCode(statementCode: String): ReconciliationStatement?
    fun findFirstBySettlementOrderCodeAndStatusNot(
        settlementOrderCode: String,
        excludedStatus: ReconciliationStatus,
    ): ReconciliationStatement?

    @Query(
        """
        SELECT r FROM ReconciliationStatement r
        WHERE (:counterpartyCode IS NULL OR r.counterpartyCode = :counterpartyCode)
          AND (:settlementOrderCode IS NULL OR r.settlementOrderCode = :settlementOrderCode)
          AND (:status IS NULL OR r.status = :status)
        ORDER BY r.id DESC
        """,
    )
    fun search(
        @Param("counterpartyCode") counterpartyCode: String?,
        @Param("settlementOrderCode") settlementOrderCode: String?,
        @Param("status") status: ReconciliationStatus?,
        pageable: Pageable,
    ): Page<ReconciliationStatement>
}

@Repository
@Profile("db")
class JpaReconciliationStatementRepositoryAdapter(
    private val inner: JpaReconciliationStatementRepositoryInner,
) : ReconciliationStatementRepository {

    override fun save(entity: ReconciliationStatement): ReconciliationStatement = inner.save(entity)
    override fun findById(id: Long): ReconciliationStatement? = inner.findById(id).orElse(null)
    override fun findAll(): List<ReconciliationStatement> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ReconciliationStatement> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(statementCode: String): ReconciliationStatement? =
        inner.findByStatementCode(statementCode)

    override fun findActiveBySettlementOrderCode(settlementOrderCode: String): ReconciliationStatement? =
        inner.findFirstBySettlementOrderCodeAndStatusNot(settlementOrderCode, ReconciliationStatus.CANCELLED)

    override fun search(
        counterpartyCode: String?,
        settlementOrderCode: String?,
        status: ReconciliationStatus?,
        pageable: Pageable,
    ): Page<ReconciliationStatement> = inner.search(
        counterpartyCode?.trim()?.takeIf { it.isNotEmpty() },
        settlementOrderCode?.trim()?.takeIf { it.isNotEmpty() },
        status,
        pageable,
    )
}
