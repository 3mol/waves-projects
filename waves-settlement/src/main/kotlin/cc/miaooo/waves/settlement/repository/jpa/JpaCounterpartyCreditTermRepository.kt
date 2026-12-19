package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import cc.miaooo.waves.settlement.repository.CounterpartyCreditTermRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaCounterpartyCreditTermRepositoryInner : JpaRepository<CounterpartyCreditTerm, Long> {
    fun findByTermCode(termCode: String): CounterpartyCreditTerm?
    fun findByCounterpartyTypeAndCounterpartyCode(
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): CounterpartyCreditTerm?

    @Query(
        """
        SELECT t FROM CounterpartyCreditTerm t
        WHERE (:counterpartyType IS NULL OR t.counterpartyType = :counterpartyType)
          AND (:counterpartyCode IS NULL OR t.counterpartyCode = :counterpartyCode)
          AND (:status IS NULL OR t.status = :status)
        ORDER BY t.id DESC
        """,
    )
    fun search(
        @Param("counterpartyType") counterpartyType: CounterpartyType?,
        @Param("counterpartyCode") counterpartyCode: String?,
        @Param("status") status: Int?,
        pageable: Pageable,
    ): Page<CounterpartyCreditTerm>
}

@Repository
@Profile("db")
class JpaCounterpartyCreditTermRepositoryAdapter(
    private val inner: JpaCounterpartyCreditTermRepositoryInner,
) : CounterpartyCreditTermRepository {

    override fun save(entity: CounterpartyCreditTerm): CounterpartyCreditTerm = inner.save(entity)
    override fun findById(id: Long): CounterpartyCreditTerm? = inner.findById(id).orElse(null)
    override fun findAll(): List<CounterpartyCreditTerm> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<CounterpartyCreditTerm> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByTermCode(termCode: String): CounterpartyCreditTerm? =
        inner.findByTermCode(termCode)

    override fun findByCounterparty(
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): CounterpartyCreditTerm? =
        inner.findByCounterpartyTypeAndCounterpartyCode(counterpartyType, counterpartyCode)

    override fun search(
        counterpartyType: CounterpartyType?,
        counterpartyCode: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<CounterpartyCreditTerm> = inner.search(
        counterpartyType,
        counterpartyCode?.trim()?.takeIf { it.isNotEmpty() },
        status,
        pageable,
    )
}
