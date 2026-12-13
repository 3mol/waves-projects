package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.repository.InMemoryRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Repository
import java.time.LocalDate

@Repository
@Profile("in-memory")
class InMemoryExchangeRateRepository : InMemoryRepository<ExchangeRate>(), ExchangeRateRepository {

    // 使「唯一性校验 + 落库」成为原子操作：db profile 由唯一索引 uk_exchange_rate_pair_date 兜底，
    // 这里用写锁对齐其语义，避免并发创建同一「币种对 + 生效日期」的记录时出现重复
    private val writeLock = Any()

    override fun save(entity: ExchangeRate): ExchangeRate = synchronized(writeLock) {
        val uniqueKeyOccupiedByOther = store.values.any {
            it.id != entity.id &&
                it.fromCurrency == entity.fromCurrency &&
                it.toCurrency == entity.toCurrency &&
                it.effectiveDate == entity.effectiveDate
        }
        if (uniqueKeyOccupiedByOther) {
            throw BusinessException(
                BusinessException.EXCHANGE_RATE_INVALID,
                "汇率已存在: ${entity.fromCurrency}->${entity.toCurrency} 生效日期 ${entity.effectiveDate}",
            )
        }
        super.save(entity)
    }

    override fun existsByFromCurrencyAndToCurrencyAndEffectiveDate(
        fromCurrency: String,
        toCurrency: String,
        effectiveDate: LocalDate,
    ): Boolean = store.values.any {
        it.fromCurrency == fromCurrency && it.toCurrency == toCurrency && it.effectiveDate == effectiveDate
    }

    override fun findEffective(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): ExchangeRate? =
        store.values
            .filter {
                it.fromCurrency == fromCurrency &&
                    it.toCurrency == toCurrency &&
                    it.status == STATUS_ENABLED &&
                    it.effectiveDate <= asOfDate
            }
            .maxByOrNull { it.effectiveDate }

    override fun search(
        fromCurrency: String?,
        toCurrency: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<ExchangeRate> {
        val matched = store.values
            .filter { fromCurrency == null || it.fromCurrency == fromCurrency }
            .filter { toCurrency == null || it.toCurrency == toCurrency }
            .filter { status == null || it.status == status }
            .sortedWith(
                compareBy<ExchangeRate> { it.fromCurrency }
                    .thenBy { it.toCurrency }
                    .thenByDescending { it.effectiveDate }
                    .thenByDescending { it.id },
            )
        val from = pageable.offset.toInt().coerceAtMost(matched.size)
        val to = (from + pageable.pageSize).coerceAtMost(matched.size)
        val content = if (from >= to) emptyList() else matched.subList(from, to)
        return PageImpl(content, pageable, matched.size.toLong())
    }

    private companion object {
        const val STATUS_ENABLED = 1
    }
}
