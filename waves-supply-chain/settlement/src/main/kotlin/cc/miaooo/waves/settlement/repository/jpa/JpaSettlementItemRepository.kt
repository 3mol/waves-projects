package cc.miaooo.waves.settlement.repository.jpa

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.settlement.entity.SettlementItem
import cc.miaooo.waves.settlement.repository.SettlementItemRepository
import org.springframework.context.annotation.Profile
import org.springframework.dao.DataIntegrityViolationException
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

    fun findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndCurrencyCodeAndSettlementOrderCodeIsNull(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
        currencyCode: String,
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

    /**
     * 原子按来源创建（#81）：先查已存在则返回之；否则 saveAndFlush 插入。
     * 并发窗口内两个事务同时插入同来源记录时，只有一个成功，另一个撞
     * uk_settlement_item_source 唯一约束，翻译为 9001（并发冲突，可安全重试）——
     * Kafka 消费失败重投后走 findBySource 快路径命中返回，实现 at-least-once 自愈幂等。
     * 注意：撞约束后当前事务已被数据库中止（PG），不得在本事务内继续查询，
     * 直接上抛让 @Transactional 回滚。
     */
    override fun saveIfAbsentBySource(entity: SettlementItem): SettlementItem {
        inner.findBySourceTypeAndSourceCode(entity.sourceType, entity.sourceCode)?.let { return it }
        return try {
            inner.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            throw BusinessException(
                BusinessException.CONCURRENT_CONFLICT,
                "结算明细来源已存在（并发重复消费）: sourceType=${entity.sourceType}, sourceCode=${entity.sourceCode}",
                e
            )
        }
    }

    override fun findUnbilled(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
    ): List<SettlementItem> =
        inner.findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndSettlementOrderCodeIsNull(
            direction, counterpartyType, counterpartyCode,
        )

    override fun findUnbilledByCurrency(
        direction: SettlementDirection,
        counterpartyType: CounterpartyType,
        counterpartyCode: String,
        currencyCode: String,
    ): List<SettlementItem> =
        inner.findByDirectionAndCounterpartyTypeAndCounterpartyCodeAndCurrencyCodeAndSettlementOrderCodeIsNull(
            direction, counterpartyType, counterpartyCode, currencyCode.trim().uppercase(),
        )
}
