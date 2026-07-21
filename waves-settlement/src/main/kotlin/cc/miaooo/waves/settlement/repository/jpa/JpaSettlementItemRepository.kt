package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.settlement.entity.SettlementItem
import cc.miaooo.waves.settlement.repository.SettlementItemRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

interface JpaSettlementItemRepositoryInner : JpaRepository<SettlementItem, Long> {
    fun findByItemCode(code: String): SettlementItem?
    fun findBySourceTypeAndSourceCode(
        sourceType: SettlementSourceType,
        sourceCode: String,
    ): SettlementItem?

    fun findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndSettlementOrderCodeIsNull(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): List<SettlementItem>
}

@Repository
@Profile("db")
class JpaSettlementItemRepositoryAdapter(
    private val inner: JpaSettlementItemRepositoryInner,
) : SettlementItemRepository {

    override fun save(entity: SettlementItem): SettlementItem = inner.save(entity)

    override fun findById(id: Long): SettlementItem? = inner.findById(id).orElse(null)

    override fun findAll(): List<SettlementItem> = inner.findAll()

    override fun findAll(pageable: Pageable): Page<SettlementItem> = inner.findAll(pageable)

    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByCode(itemCode: String): SettlementItem? = inner.findByItemCode(itemCode)

    override fun findBySource(sourceType: SettlementSourceType, sourceCode: String): SettlementItem? =
        inner.findBySourceTypeAndSourceCode(sourceType, sourceCode)

    override fun findUnbilled(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): List<SettlementItem> =
        inner.findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndSettlementOrderCodeIsNull(
            direction, counterpartyType, counterpartyCode,
        )
}
