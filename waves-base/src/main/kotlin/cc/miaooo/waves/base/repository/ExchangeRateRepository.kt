package cc.miaooo.waves.base.repository

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.common.repository.Repository
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import java.time.LocalDate

interface ExchangeRateRepository : Repository<ExchangeRate, Long> {

    /** 唯一键 `(fromCurrency, toCurrency, effectiveDate)` 是否已存在。 */
    fun existsByFromCurrencyAndToCurrencyAndEffectiveDate(
        fromCurrency: String,
        toCurrency: String,
        effectiveDate: LocalDate,
    ): Boolean

    /**
     * 查询 `asOfDate` 当日已生效的最新一条启用汇率：`status = 1 AND effectiveDate <= asOfDate`，
     * 多条时按 `effectiveDate DESC` 取最新。
     */
    fun findEffective(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): ExchangeRate?

    /** 条件分页检索：三个过滤条件均可空（为空表示不过滤），按币种对升序、生效日期降序。 */
    fun search(
        fromCurrency: String?,
        toCurrency: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<ExchangeRate>
}
