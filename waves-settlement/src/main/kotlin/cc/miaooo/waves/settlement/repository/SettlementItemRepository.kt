package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.SettlementItem

interface SettlementItemRepository : Repository<SettlementItem, Long> {

    fun findByCode(itemCode: String): SettlementItem?

    fun findBySource(sourceType: SettlementSourceType, sourceCode: String): SettlementItem?

    fun findUnbilled(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String
    ): List<SettlementItem>
}
