package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface CounterpartyCreditTermRepository : Repository<CounterpartyCreditTerm, Long> {
    fun findByTermCode(termCode: String): CounterpartyCreditTerm?
    fun findByCounterparty(counterpartyType: CounterpartyType, counterpartyCode: String): CounterpartyCreditTerm?
    fun search(
        counterpartyType: CounterpartyType?,
        counterpartyCode: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<CounterpartyCreditTerm>
}
