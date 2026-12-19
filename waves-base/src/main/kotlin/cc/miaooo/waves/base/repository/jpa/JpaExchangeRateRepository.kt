package cc.miaooo.waves.base.repository.jpa

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.base.repository.ExchangeRateRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.LocalDate

interface JpaExchangeRateRepositoryInner : JpaRepository<ExchangeRate, Long> {
    fun existsByFromCurrencyAndToCurrencyAndEffectiveDate(
        fromCurrency: String,
        toCurrency: String,
        effectiveDate: LocalDate,
    ): Boolean

    fun findFirstByFromCurrencyAndToCurrencyAndStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateDescIdDesc(
        fromCurrency: String,
        toCurrency: String,
        status: Int,
        effectiveDate: LocalDate,
    ): ExchangeRate?

    @Query(
        """
        SELECT r FROM ExchangeRate r
        WHERE (:fromCurrency IS NULL OR r.fromCurrency = :fromCurrency)
          AND (:toCurrency IS NULL OR r.toCurrency = :toCurrency)
          AND (:status IS NULL OR r.status = :status)
        ORDER BY r.fromCurrency ASC, r.toCurrency ASC, r.effectiveDate DESC, r.id DESC
        """,
    )
    fun search(
        @Param("fromCurrency") fromCurrency: String?,
        @Param("toCurrency") toCurrency: String?,
        @Param("status") status: Int?,
        pageable: Pageable,
    ): Page<ExchangeRate>
}

@Repository
@Profile("db")
class JpaExchangeRateRepositoryAdapter(
    private val inner: JpaExchangeRateRepositoryInner,
) : ExchangeRateRepository {

    override fun save(entity: ExchangeRate): ExchangeRate = inner.save(entity)
    override fun findById(id: Long): ExchangeRate? = inner.findById(id).orElse(null)
    override fun findAll(): List<ExchangeRate> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<ExchangeRate> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun existsByFromCurrencyAndToCurrencyAndEffectiveDate(
        fromCurrency: String,
        toCurrency: String,
        effectiveDate: LocalDate,
    ): Boolean = inner.existsByFromCurrencyAndToCurrencyAndEffectiveDate(fromCurrency, toCurrency, effectiveDate)

    override fun findEffective(fromCurrency: String, toCurrency: String, asOfDate: LocalDate): ExchangeRate? =
        inner.findFirstByFromCurrencyAndToCurrencyAndStatusAndEffectiveDateLessThanEqualOrderByEffectiveDateDescIdDesc(
            fromCurrency,
            toCurrency,
            STATUS_ENABLED,
            asOfDate,
        )

    override fun search(
        fromCurrency: String?,
        toCurrency: String?,
        status: Int?,
        pageable: Pageable,
    ): Page<ExchangeRate> = inner.search(fromCurrency, toCurrency, status, pageable)

    private companion object {
        const val STATUS_ENABLED = 1
    }
}
