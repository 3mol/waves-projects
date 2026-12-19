package cc.miaooo.waves.settlement.repository

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.settlement.entity.SettlementItem

interface SettlementItemRepository : Repository<SettlementItem, Long> {

    fun findByCode(itemCode: String): SettlementItem?

    fun findBySource(sourceType: SettlementSourceType, sourceCode: String): SettlementItem?

    /** 按 (source_type, source_code) 原子创建（#81）：已存在则返回已存在实体，否则插入。
     *  并发窗口内同来源只落一条，是事件重复消费的最终幂等防线。 */
    fun saveIfAbsentBySource(entity: SettlementItem): SettlementItem

    fun findUnbilled(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String
    ): List<SettlementItem>

    fun findUnbilledByCurrency(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
        currencyCode: String,
    ): List<SettlementItem>
}
