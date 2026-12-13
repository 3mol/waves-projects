package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.ResolvedExchangeRateClientResponse
import cc.miaooo.waves.common.enum.ExchangeRateSource
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.math.BigDecimal
import java.net.InetSocketAddress
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * BaseExchangeRateFeignClient 的线上契约：通过真实 Feign 代理发起调用，断言落到 HTTP 请求行上的查询串，
 * 而不仅是反射检查注解。核心守护点是 `asOf` 的日期格式——OpenFeign 对 LocalDate 查询参数默认按 JVM 默认
 * 区域设置的短日期样式序列化（zh_CN 得到 2026/6/1、en_US 得到 6/1/26），必须由 `@DateTimeFormat` 固定为
 * ISO 的 yyyy-MM-dd，否则客户端与服务端的默认区域设置不一致时汇率解析会失败或悄悄落到错误日期。
 */
@Tag("exchange-rate")
@SpringBootTest(classes = [BaseExchangeRateFeignClientWireTest.App::class])
class BaseExchangeRateFeignClientWireTest {

    @EnableAutoConfiguration
    @EnableFeignClients(clients = [BaseExchangeRateFeignClient::class])
    class App

    @Autowired
    private lateinit var client: BaseExchangeRateFeignClient

    @Test
    @DisplayName("Feign 调用：asOf 以 ISO 格式 yyyy-MM-dd 发送，不随 JVM 默认区域设置变化，响应可正常解码")
    fun resolveRateSendsIsoDateRegardlessOfLocale() {
        receivedQueries.clear()
        val originalLocale = Locale.getDefault()
        try {
            // en_US 的短日期样式是 6/1/26：一旦 @DateTimeFormat(iso = DATE) 被误删，下面的断言会立即失败
            Locale.setDefault(Locale.US)

            val response = client.resolveRate("USD", "CNY", LocalDate.of(2026, 6, 1))

            assertThat(receivedQueries).containsExactly("from=USD&to=CNY&asOf=2026-06-01")
            assertThat(response.code).isEqualTo(200)
            assertThat(response.data).isEqualTo(
                ResolvedExchangeRateClientResponse(
                    fromCurrency = "USD",
                    toCurrency = "CNY",
                    rate = BigDecimal("7.200000"),
                    effectiveDate = LocalDate.of(2026, 1, 1),
                    asOfDate = LocalDate.of(2026, 6, 1),
                    inverted = false,
                    source = ExchangeRateSource.SYSTEM_SEED,
                ),
            )
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @DisplayName("Feign 调用：asOf 为空时不发送该参数")
    fun resolveRateOmitsAsOfWhenNull() {
        receivedQueries.clear()
        client.resolveRate("CNY", "usd")

        assertThat(receivedQueries).containsExactly("from=CNY&to=usd")
    }

    companion object {

        private val receivedQueries = CopyOnWriteArrayList<String>()
        private lateinit var stubServer: HttpServer

        @JvmStatic
        @BeforeAll
        fun startStubServer() {
            stubServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            stubServer.createContext(RESOLVE_PATH) { exchange ->
                receivedQueries += exchange.requestURI.rawQuery.orEmpty()
                val body = STUB_RESPONSE.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            stubServer.start()
        }

        @JvmStatic
        @AfterAll
        fun stopStubServer() {
            stubServer.stop(0)
        }

        @JvmStatic
        @DynamicPropertySource
        fun stubBaseUrl(registry: DynamicPropertyRegistry) {
            registry.add("base.service.url") { "http://127.0.0.1:${stubServer.address.port}" }
        }

        private const val RESOLVE_PATH = "/api/base/exchange-rates/resolve"

        /** 与 waves-base 真实响应同形的一段报文（正向命中）。 */
        private const val STUB_RESPONSE =
            """{"code":200,"message":"success","data":{"fromCurrency":"USD","toCurrency":"CNY","rate":7.200000,""" +
                """"effectiveDate":"2026-01-01","asOfDate":"2026-06-01","inverted":false,"source":"SYSTEM_SEED"}}"""
    }
}
