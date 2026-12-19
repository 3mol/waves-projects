package cc.miaooo.waves.settlement.service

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

class SettlementBaseFinanceClientTest {

    private val asOf = LocalDate.of(2026, 12, 19)

    @Test
    fun `NoOp and disabled Feign client return identity or throw 9108`() {
        assertThat(NoOpSettlementBaseFinanceClient.resolveRate("cny", "CNY", asOf))
            .isEqualByComparingTo("1.000000")
        val noOpEx = assertThrows(BusinessException::class.java) {
            NoOpSettlementBaseFinanceClient.resolveRate("USD", "CNY", asOf)
        }
        assertThat(noOpEx.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)

        val feign = mock(BaseExchangeRateFeignClient::class.java)
        val disabled = FeignSettlementBaseFinanceClient(feign, validationEnabled = false, baseCurrency = "CNY")
        assertThat(disabled.resolveRate("CNY", "CNY", asOf)).isEqualByComparingTo("1.000000")
        val disEx = assertThrows(BusinessException::class.java) {
            disabled.resolveRate("USD", "CNY", asOf)
        }
        assertThat(disEx.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
    }

    @Test
    fun `enabled Feign client caches rate and rejects non-positive rates`() {
        val feign = mock(BaseExchangeRateFeignClient::class.java)
        val clock = Clock.fixed(Instant.parse("2026-12-19T08:00:00Z"), ZoneOffset.UTC)
        val client = FeignSettlementBaseFinanceClient(feign, validationEnabled = true, baseCurrency = "CNY", clock = clock)

        `when`(feign.resolveRate("USD", "CNY", asOf)).thenReturn(
            ResponseDto.success(
                ResolvedExchangeRateClientResponse("USD", "CNY", BigDecimal("7.200000"), asOf, asOf, false, ExchangeRateSource.SYSTEM_SEED),
            ),
        )
        assertThat(client.resolveRate("usd", "cny", asOf)).isEqualByComparingTo("7.200000")
        assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualByComparingTo("7.200000")
        verify(feign, times(1)).resolveRate("USD", "CNY", asOf)

        `when`(feign.resolveRate("EUR", "CNY", asOf)).thenReturn(
            ResponseDto.success(
                ResolvedExchangeRateClientResponse("EUR", "CNY", BigDecimal.ZERO, asOf, asOf, false, ExchangeRateSource.MANUAL),
            ),
        )
        val ex = assertThrows(BusinessException::class.java) {
            client.resolveRate("EUR", "CNY", asOf)
        }
        assertThat(ex.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
    }
}
