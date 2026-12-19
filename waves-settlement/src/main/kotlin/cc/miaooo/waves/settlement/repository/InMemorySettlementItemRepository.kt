package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.repository.InMemoryRepository
import cc.miaooo.waves.settlement.entity.SettlementItem
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Repository

@Repository
@Profile("in-memory")
class InMemorySettlementItemRepository : InMemoryRepository<SettlementItem>(), SettlementItemRepository {

    override fun findByCode(itemCode: String): SettlementItem? =
        store.values.find { it.itemCode == itemCode }

    override fun findBySource(sourceType: SettlementSourceType, sourceCode: String): SettlementItem? =
        store.values.find { it.sourceType == sourceType && it.sourceCode == sourceCode }

    // synchronized 保证「判重 + 保存」原子，双线程并发 create 同来源时只落一条（#81）
    override fun saveIfAbsentBySource(entity: SettlementItem): SettlementItem = synchronized(store) {
        findBySource(entity.sourceType, entity.sourceCode) ?: save(entity)
    }

    override fun findUnbilled(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String
    ): List<SettlementItem> = store.values.filter {
        it.settlementOrderCode == null &&
            it.direction == direction &&
            it.counterpartyType == counterpartyType &&
            it.counterpartyCode == counterpartyCode
    }.toList()

    override fun findUnbilledByCurrency(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
        currencyCode: String,
    ): List<SettlementItem> = store.values.filter {
        it.settlementOrderCode == null &&
            it.direction == direction &&
            it.counterpartyType == counterpartyType &&
            it.counterpartyCode == counterpartyCode &&
            it.currencyCode.equals(currencyCode, ignoreCase = true)
    }.toList()
}
