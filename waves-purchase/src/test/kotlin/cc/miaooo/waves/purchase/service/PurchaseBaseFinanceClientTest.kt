package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.base.client.BaseDictFeignClient
import cc.miaooo.waves.base.client.BaseExchangeRateFeignClient
import cc.miaooo.waves.base.client.dto.DictValidationClientResponse
import cc.miaooo.waves.base.client.dto.ResolvedExchangeRateClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@Tag("purchase")
@ExtendWith(MockitoExtension::class)
class PurchaseBaseFinanceClientTest {

    @Mock
    private lateinit var dictClient: BaseDictFeignClient

    @Mock
    private lateinit var rateClient: BaseExchangeRateFeignClient

    private val asOf: LocalDate = LocalDate.of(2026, 12, 13)

    @Nested
    inner class NoOpClient {

        private val client = NoOpPurchaseBaseFinanceClient

        @Test
        @DisplayName("同币种返回恒等汇率 1.000000，不调用任何远程服务")
        fun shouldReturnIdentityRateForSameCurrency() {
            assertThat(client.resolveRate(" cny ", "CNY")).isEqualTo(BigDecimal("1.000000"))
            assertThat(client.resolveRate("USD", "usd")).isEqualTo(BigDecimal("1.000000"))
        }

        @Test
        @DisplayName("跨币种无法解析时显式返回 9108，而不是把外币静默按 1 折算")
        fun shouldRejectCrossCurrencyRate() {
            assertThatThrownBy { client.resolveRate("USD", "CNY") }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
                    assertThat(it.message).contains("USD -> CNY").contains("exchangeRate")
                }
        }

        @Test
        @DisplayName("字典校验为空操作")
        fun shouldSkipDictValidation() {
            client.validateDictCodes("CURRENCY", listOf("NOT-A-CURRENCY"), 4020)
        }

        @Test
        @DisplayName("锁定汇率：本位币缺省锁定 1，显式传入必须为 1")
        fun shouldLockBaseCurrencyRate() {
            assertThat(client.lockCurrency(" cny ", null)).isEqualTo(PurchaseCurrency("CNY", BigDecimal("1.000000")))
            assertThat(client.lockCurrency("CNY", BigDecimal("1.00000004")).exchangeRate).isEqualTo(BigDecimal("1.000000"))

            assertThatThrownBy { client.lockCurrency("CNY", BigDecimal("1.5")) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
        }

        @Test
        @DisplayName("锁定汇率：外币显式传入时按 6 位小数锁定，非正数返回 9109")
        fun shouldLockExplicitForeignRate() {
            val currency = client.lockCurrency(" usd ", BigDecimal("7.2"))

            assertThat(currency).isEqualTo(PurchaseCurrency("USD", BigDecimal("7.200000")))
            assertThatThrownBy { client.lockCurrency("USD", BigDecimal.ZERO) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
            assertThatThrownBy { client.lockCurrency("USD", BigDecimal("-7.2")) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
            // 舍入后为 0 的极小正数同样视为非法，避免落库后变成零汇率
            assertThatThrownBy { client.lockCurrency("USD", BigDecimal("0.0000001")) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
        }

        @Test
        @DisplayName("锁定汇率：外币未传汇率时走解析逻辑，无法解析返回 9108；空白或超长币种返回 9109")
        fun shouldResolveOrRejectForeignRate() {
            assertThatThrownBy { client.lockCurrency("usd", null) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
                }
            assertThatThrownBy { client.lockCurrency("   ", null) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
            assertThatThrownBy { client.lockCurrency("ABCDEFGHIJKLMNOPQ", null) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
        }
    }

    @Nested
    inner class FeignClient {

        @Test
        @DisplayName("开关关闭：不校验字典、不解析汇率，跨币种返回 9108")
        fun shouldBypassRemoteCallsWhenValidationDisabled() {
            val client = feignClient(validationEnabled = false)

            client.validateDictCodes("CURRENCY", listOf("XXX"), 9109)
            assertThat(client.resolveRate("CNY", "cny")).isEqualTo(BigDecimal("1.000000"))
            assertThatThrownBy { client.resolveRate("USD", "CNY") }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
                }
            verifyNoInteractions(dictClient, rateClient)
        }

        @Test
        @DisplayName("字典校验：编码全部命中时放行；存在无效编码时按调用方指定的错误码抛出")
        fun shouldValidateDictCodesWhenEnabled() {
            val client = feignClient(validationEnabled = true)
            `when`(dictClient.validateCodes("COST_ITEM_TYPE", listOf("FREIGHT")))
                .thenReturn(ResponseDto.success(DictValidationClientResponse("COST_ITEM_TYPE", valid = true)))
            `when`(dictClient.validateCodes("CURRENCY", listOf("XXX")))
                .thenReturn(ResponseDto.success(DictValidationClientResponse("CURRENCY", valid = false, invalidCodes = listOf("XXX"))))

            client.validateDictCodes("COST_ITEM_TYPE", listOf("FREIGHT"), 4020)

            assertThatThrownBy { client.validateDictCodes("CURRENCY", listOf("XXX"), 9109) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(9109)
                    assertThat(it.message).contains("CURRENCY").contains("XXX")
                }
        }

        @Test
        @DisplayName("字典校验：编码列表为空时不调用远程服务")
        fun shouldSkipEmptyCodes() {
            feignClient(validationEnabled = true).validateDictCodes("CURRENCY", emptyList(), 9109)

            verifyNoInteractions(dictClient)
        }

        @Test
        @DisplayName("字典校验：上游业务失败时透传上游错误码")
        fun shouldPropagateUpstreamDictFailure() {
            val client = feignClient(validationEnabled = true)
            `when`(dictClient.validateCodes("CURRENCY", listOf("USD")))
                .thenReturn(ResponseDto.error(500, "base 服务不可用"))

            assertThatThrownBy { client.validateDictCodes("CURRENCY", listOf("USD"), 9109) }
                .isInstanceOfSatisfying(BusinessException::class.java) { assertThat(it.code).isEqualTo(500) }
        }

        @Test
        @DisplayName("汇率解析：同币种不查远程；跨币种调用 Feign 并按 6 位小数锁定")
        fun shouldResolveRateThroughFeign() {
            val client = feignClient(validationEnabled = true)
            `when`(rateClient.resolveRate("USD", "CNY", asOf))
                .thenReturn(ResponseDto.success(resolvedRate("7.1234564")))

            assertThat(client.resolveRate("CNY", "cny", asOf)).isEqualTo(BigDecimal("1.000000"))
            assertThat(client.resolveRate(" usd ", "cny", asOf)).isEqualTo(BigDecimal("7.123456"))
        }

        @Test
        @DisplayName("汇率缓存：60 秒内同一币种对与业务日期只调用一次，TTL 到期后重新解析")
        fun shouldCacheResolvedRateForTtl() {
            val clock = MutableClock()
            val client = FeignPurchaseBaseFinanceClient(dictClient, rateClient, true, "CNY", clock)
            `when`(rateClient.resolveRate("USD", "CNY", asOf))
                .thenReturn(ResponseDto.success(resolvedRate("7.200000")))
                .thenReturn(ResponseDto.success(resolvedRate("7.300000")))

            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            assertThat(client.resolveRate("usd", "cny", asOf)).isEqualTo(BigDecimal("7.200000"))
            verify(rateClient, times(1)).resolveRate("USD", "CNY", asOf)

            // 59.999 秒：仍在 TTL 内，命中缓存
            clock.advanceBy(59_999)
            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            verify(rateClient, times(1)).resolveRate("USD", "CNY", asOf)

            // 满 60 秒：缓存过期，重新解析拿到新汇率
            clock.advanceBy(1)
            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.300000"))
            verify(rateClient, times(2)).resolveRate("USD", "CNY", asOf)
        }

        @Test
        @DisplayName("汇率缓存：不同业务日期各自缓存，互不命中")
        fun shouldCachePerBusinessDate() {
            val client = feignClient(validationEnabled = true)
            val tomorrow = asOf.plusDays(1)
            `when`(rateClient.resolveRate("USD", "CNY", asOf)).thenReturn(ResponseDto.success(resolvedRate("7.200000")))
            `when`(rateClient.resolveRate("USD", "CNY", tomorrow)).thenReturn(ResponseDto.success(resolvedRate("7.250000")))

            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            assertThat(client.resolveRate("USD", "CNY", tomorrow)).isEqualTo(BigDecimal("7.250000"))
            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            verify(rateClient, times(1)).resolveRate("USD", "CNY", asOf)
            verify(rateClient, times(1)).resolveRate("USD", "CNY", tomorrow)
        }

        @Test
        @DisplayName("汇率解析：上游返回非正数或舍入后为 0 的汇率返回 9109，且失败结果不进缓存")
        fun shouldRejectNonPositiveResolvedRateWithoutCaching() {
            val client = feignClient(validationEnabled = true)
            `when`(rateClient.resolveRate("USD", "CNY", asOf))
                .thenReturn(ResponseDto.success(resolvedRate("-1")))
                .thenReturn(ResponseDto.success(resolvedRate("0.0000001")))
                .thenReturn(ResponseDto.success(resolvedRate("7.200000")))

            repeat(2) {
                assertThatThrownBy { client.resolveRate("USD", "CNY", asOf) }
                    .isInstanceOfSatisfying(BusinessException::class.java) {
                        assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                    }
            }
            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            verify(rateClient, times(3)).resolveRate("USD", "CNY", asOf)
        }

        @Test
        @DisplayName("汇率解析：上游业务失败（如 9108 无生效汇率）时透传上游错误码，且不进缓存")
        fun shouldPropagateUpstreamRateFailureWithoutCaching() {
            val client = feignClient(validationEnabled = true)
            `when`(rateClient.resolveRate("USD", "CNY", asOf))
                .thenReturn(ResponseDto.error(BusinessException.EXCHANGE_RATE_NOT_FOUND, "未找到生效汇率"))
                .thenReturn(ResponseDto.success(resolvedRate("7.200000")))

            assertThatThrownBy { client.resolveRate("USD", "CNY", asOf) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_NOT_FOUND)
                }
            assertThat(client.resolveRate("USD", "CNY", asOf)).isEqualTo(BigDecimal("7.200000"))
            verify(rateClient, times(2)).resolveRate("USD", "CNY", asOf)
        }

        @Test
        @DisplayName("汇率缓存：条目达到上限时整体清空，早先进缓存的键需要重新解析")
        fun shouldClearCacheWhenReachingMaxEntries() {
            val client = feignClient(validationEnabled = true)
            val dates = (0..1024).map { LocalDate.of(2020, 1, 1).plusDays(it.toLong()) }
            for (date in dates) {
                `when`(rateClient.resolveRate("USD", "CNY", date)).thenReturn(ResponseDto.success(resolvedRate("7.200000")))
            }

            // 先后解析 1025 个不同业务日期：第 1025 次写入前缓存被整体清空
            for (date in dates) {
                assertThat(client.resolveRate("USD", "CNY", date)).isEqualTo(BigDecimal("7.200000"))
            }
            assertThat(client.resolveRate("USD", "CNY", dates.last())).isEqualTo(BigDecimal("7.200000"))
            // Kotlin 非空 String 参数下 eq(...) 会返回 null 触发空检查，这里直接统计 mock 上的全部调用次数
            assertThat(mockingDetails(rateClient).invocations).hasSize(1025)

            // 最早缓存的那个日期已不在缓存中，必须重新解析
            client.resolveRate("USD", "CNY", dates.first())
            assertThat(mockingDetails(rateClient).invocations).hasSize(1026)
        }

        @Test
        @DisplayName("锁定汇率：启用时先校验币种字典，外币未传汇率按当日解析")
        fun shouldLockCurrencyWithDictValidationAndRateResolution() {
            val client = feignClient(validationEnabled = true)
            `when`(dictClient.validateCodes("CURRENCY", listOf("USD")))
                .thenReturn(ResponseDto.success(DictValidationClientResponse("CURRENCY", valid = true)))
            // lockCurrency 未指定业务日期时取当天，桩也按当天注册
            val today = LocalDate.now()
            `when`(rateClient.resolveRate("USD", "CNY", today))
                .thenReturn(ResponseDto.success(resolvedRate("7.200000").copy(asOfDate = today)))

            val currency = client.lockCurrency(" usd ", null)

            verify(dictClient).validateCodes("CURRENCY", listOf("USD"))
            assertThat(currency).isEqualTo(PurchaseCurrency("USD", BigDecimal("7.200000")))
        }

        @Test
        @DisplayName("锁定汇率：币种不在字典中时按汇率非法（9109）拒绝，且不再解析汇率")
        fun shouldRejectCurrencyMissingFromDict() {
            val client = feignClient(validationEnabled = true)
            `when`(dictClient.validateCodes("CURRENCY", listOf("XXX")))
                .thenReturn(ResponseDto.success(DictValidationClientResponse("CURRENCY", valid = false, invalidCodes = listOf("XXX"))))

            assertThatThrownBy { client.lockCurrency("XXX", BigDecimal("7.2")) }
                .isInstanceOfSatisfying(BusinessException::class.java) {
                    assertThat(it.code).isEqualTo(BusinessException.EXCHANGE_RATE_INVALID)
                }
            verifyNoInteractions(rateClient)
        }

        @Test
        @DisplayName("Spring 装配构造器：配置中的本位币去空白转大写后生效")
        fun shouldNormalizeBaseCurrencyFromConfiguration() {
            val client = FeignPurchaseBaseFinanceClient(dictClient, rateClient, validationEnabled = false, baseCurrency = " hkd ")

            assertThat(client.baseCurrency).isEqualTo("HKD")
            assertThat(client.lockCurrency("HKD", null).exchangeRate).isEqualTo(BigDecimal("1.000000"))
            verifyNoInteractions(dictClient, rateClient)
        }
    }

    private fun feignClient(validationEnabled: Boolean) =
        FeignPurchaseBaseFinanceClient(dictClient, rateClient, validationEnabled, "CNY", Clock.systemUTC())

    private fun resolvedRate(rate: String) = ResolvedExchangeRateClientResponse(
        fromCurrency = "USD",
        toCurrency = "CNY",
        rate = BigDecimal(rate),
        effectiveDate = LocalDate.of(2026, 1, 1),
        asOfDate = asOf,
        inverted = false,
        source = ExchangeRateSource.SYSTEM_SEED,
    )

    /** 可手动推进的时钟：用于验证汇率缓存的 TTL 边界。 */
    private class MutableClock(
        var current: Instant = Instant.parse("2026-12-13T00:00:00Z"),
    ) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = current
        fun advanceBy(milliseconds: Long) {
            current = current.plusMillis(milliseconds)
        }
    }
}
