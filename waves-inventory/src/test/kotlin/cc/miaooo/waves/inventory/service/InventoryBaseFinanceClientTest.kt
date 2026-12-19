package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.base.client.BaseExchangeRateFeignClient
import cc.miaooo.waves.base.client.dto.ResolvedExchangeRateClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class InventoryBaseFinanceClientTest {

    private val asOf = LocalDate.of(2026, 12, 19)

    @Test
    fun `NoOpInventoryBaseFinanceClient returns identity for same currency and throws 9108 otherwise`() {
        assertThat(NoOpInventoryBaseFinanceClient.resolveRate("cny", "CNY", asOf))
            .isEqualByComparingTo("1.000000")
        val ex = assertThrows(BusinessException::class.java) {
            NoOpInventoryBaseFinanceClient.resolveRate("USD", "CNY", asOf)
        }
        assertThat(ex.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
    }

    @Test
    fun `FeignInventoryBaseFinanceClient returns identity when same currency and throws 9108 when disabled`() {
        val feign = mock(BaseExchangeRateFeignClient::class.java)
        val client = FeignInventoryBaseFinanceClient(feign, validationEnabled = false, baseCurrency = "cny")

        assertThat(client.resolveRate("CNY", "CNY", asOf)).isEqualByComparingTo("1.000000")
        val ex = assertThrows(BusinessException::class.java) {
            client.resolveRate("USD", "CNY", asOf)
        }
        assertThat(ex.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
    }

    @Test
    fun `FeignInventoryBaseFinanceClient caches resolved rate and rejects non-positive rates`() {
        val feign = mock(BaseExchangeRateFeignClient::class.java)
        val clock = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC)
        val client = FeignInventoryBaseFinanceClient(feign, validationEnabled = true, baseCurrency = "CNY", clock = clock)

        `when`(feign.resolveRate("USD", "CNY", asOf)).thenReturn(
            ResponseDto.success(
                ResolvedExchangeRateClientResponse(
                    fromCurrency = "USD",
                    toCurrency = "CNY",
                    rate = BigDecimal("7.234567"),
                    effectiveDate = asOf,
                    asOfDate = asOf,
                    inverted = false,
                    source = ExchangeRateSource.SYSTEM_SEED,
                ),
            ),
        )

        val r1 = client.resolveRate("usd", "cny", asOf)
        val r2 = client.resolveRate("USD", "CNY", asOf)
        assertThat(r1).isEqualByComparingTo("7.234567")
        assertThat(r2).isEqualByComparingTo("7.234567")
        verify(feign, times(1)).resolveRate("USD", "CNY", asOf)

        `when`(feign.resolveRate("EUR", "CNY", asOf)).thenReturn(
            ResponseDto.success(
                ResolvedExchangeRateClientResponse(
                    fromCurrency = "EUR",
                    toCurrency = "CNY",
                    rate = BigDecimal.ZERO,
                    effectiveDate = asOf,
                    asOfDate = asOf,
                    inverted = false,
                    source = ExchangeRateSource.MANUAL,
                ),
            ),
        )
        val invalidEx = assertThrows(BusinessException::class.java) {
            client.resolveRate("EUR", "CNY", asOf)
        }
        assertThat(invalidEx.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
    }
}
