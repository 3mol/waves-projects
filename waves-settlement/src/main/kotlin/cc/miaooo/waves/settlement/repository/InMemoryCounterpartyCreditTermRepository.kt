package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.settlement.entity.CounterpartyCreditTerm
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemoryCounterpartyCreditTermRepository :
    InMemoryRepository<CounterpartyCreditTerm>(),
    CounterpartyCreditTermRepository {

    override fun findByTermCode(termCode: String): CounterpartyCreditTerm? =
        store.values.find { it.termCode == termCode }

    override fun findByCounterparty(
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): CounterpartyCreditTerm? =
        store.values.find {
            it.counterpartyType == counterpartyType && it.counterpartyCode == counterpartyCode
        }

    override fun search(
        counterpartyType: CounterpartyType?,
        counterpartyCode: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<CounterpartyCreditTerm> {
        val normCode = counterpartyCode?.trim()?.takeIf { it.isNotEmpty() }
        val matched = store.values
            .filter { counterpartyType == null || it.counterpartyType == counterpartyType }
            .filter { normCode == null || it.counterpartyCode == normCode }
            .filter { status == null || it.status == status }
            .sortedByDescending { it.id ?: 0L }
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        return PageImpl(if (from >= to) emptyList() else matched.subList(from, to), pageable, matched.size.toLong())
    }
}
