package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.base.repository.ExchangeRateRepository
import cc.miaooo.waves.common.enum.ExchangeRateSource
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDate

/**
 * in-memory profile 的内置汇率种子，数据与 Flyway `V4__exchange_rate.sql` 的 INSERT 保持同一份
 * （两处必须同步修改），保证两个 profile 启动后可用汇率一致。
 */
@Component
@Profile("in-memory")
class BuiltinExchangeRateSeeder(
    private val exchangeRateRepository: ExchangeRateRepository,
) : ApplicationRunner {

    override fun run(args: ApplicationArguments?) {
        seedAll()
    }

    fun seedAll() {
        SEED_RATES.forEach { seed ->
            if (!exchangeRateRepository.existsByFromCurrencyAndToCurrencyAndEffectiveDate(
                    seed.fromCurrency,
                    seed.toCurrency,
                    SEED_EFFECTIVE_DATE,
                )
            ) {
                exchangeRateRepository.save(seed.toEntity())
            }
        }
    }

    /** 单条种子汇率：1 单位 [fromCurrency] = [rate] 单位 [toCurrency]。 */
    data class SeedRate(
        val fromCurrency: String,
        val toCurrency: String,
        val rate: BigDecimal,
    ) {
        fun toEntity(): ExchangeRate = ExchangeRate().apply {
            fromCurrency = this@SeedRate.fromCurrency
            toCurrency = this@SeedRate.toCurrency
            this.rate = this@SeedRate.rate.setScale(RATE_SCALE)
            effectiveDate = SEED_EFFECTIVE_DATE
            source = ExchangeRateSource.SYSTEM_SEED
            status = STATUS_ENABLED
        }
    }

    companion object {
        val SEED_EFFECTIVE_DATE: LocalDate = LocalDate.of(2026, 1, 1)

        /** 人民币基准汇率：CNY->CNY 恒等 + 6 种常用外币兑 CNY */
        val SEED_RATES: List<SeedRate> = listOf(
            SeedRate("CNY", "CNY", BigDecimal("1.000000")),
            SeedRate("USD", "CNY", BigDecimal("7.200000")),
            SeedRate("EUR", "CNY", BigDecimal("7.850000")),
            SeedRate("GBP", "CNY", BigDecimal("9.150000")),
            SeedRate("JPY", "CNY", BigDecimal("0.048000")),
            SeedRate("CAD", "CNY", BigDecimal("5.250000")),
            SeedRate("AUD", "CNY", BigDecimal("4.700000")),
        )

        private const val RATE_SCALE = 6
        private const val STATUS_ENABLED = 1
    }
}
