package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.entity.ExchangeRate
import cc.miaooo.waves.base.repository.InMemoryExchangeRateRepository
import cc.miaooo.waves.common.enum.ExchangeRateSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

@Tag("exchange-rate")
class BuiltinExchangeRateSeederTest {

    @Test
    @DisplayName("预置 7 条 2026-01-01 生效的人民币基准汇率，重复执行不重复插入")
    fun seedsSevenBaselineRatesIdempotently() {
        val repo = InMemoryExchangeRateRepository()
        val seeder = BuiltinExchangeRateSeeder(repo)

        seeder.run(null)
        seeder.seedAll()

        val all = repo.findAll()
        assertThat(all).hasSize(7)
        val rateByPair = all.associate { "${it.fromCurrency}->${it.toCurrency}" to it.rate }
        assertThat(rateByPair).containsOnlyKeys(
            "CNY->CNY", "USD->CNY", "EUR->CNY", "GBP->CNY", "JPY->CNY", "CAD->CNY", "AUD->CNY",
        )
        assertThat(rateByPair["CNY->CNY"]).isEqualTo(BigDecimal("1.000000"))
        assertThat(rateByPair["USD->CNY"]).isEqualTo(BigDecimal("7.200000"))
        assertThat(rateByPair["EUR->CNY"]).isEqualTo(BigDecimal("7.850000"))
        assertThat(rateByPair["GBP->CNY"]).isEqualTo(BigDecimal("9.150000"))
        assertThat(rateByPair["JPY->CNY"]).isEqualTo(BigDecimal("0.048000"))
        assertThat(rateByPair["CAD->CNY"]).isEqualTo(BigDecimal("5.250000"))
        assertThat(rateByPair["AUD->CNY"]).isEqualTo(BigDecimal("4.700000"))

        assertThat(all).allSatisfy {
            assertThat(it.effectiveDate).isEqualTo(LocalDate.of(2026, 1, 1))
            assertThat(it.source).isEqualTo(ExchangeRateSource.SYSTEM_SEED)
            assertThat(it.status).isEqualTo(1)
        }
    }

    @Test
    @DisplayName("预置不覆盖同币种对同生效日期的既有记录")
    fun seedDoesNotOverwriteExistingRecord() {
        val repo = InMemoryExchangeRateRepository()
        val manual = ExchangeRate().apply {
            fromCurrency = "USD"
            toCurrency = "CNY"
            rate = BigDecimal("7.9")
            effectiveDate = BuiltinExchangeRateSeeder.SEED_EFFECTIVE_DATE
        }
        repo.save(manual)

        BuiltinExchangeRateSeeder(repo).seedAll()

        assertThat(repo.findAll()).hasSize(7)
        val untouched = repo.findById(manual.id!!)!!
        assertThat(untouched.rate).isEqualTo(BigDecimal("7.9"))
        assertThat(untouched.source).isEqualTo(ExchangeRateSource.MANUAL)
    }
}
