package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.WavesBaseApplication
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import com.jayway.jsonpath.JsonPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.LocalDate

/**
 * 汇率主数据 HTTP 接口测试。
 * 应用上下文与同模块其他 WebTest 共用缓存（in-memory 数据互通），因此只断言
 * 其他测试不会改动的数据（预置的 JPY、以及本类独占的 USD->EUR）。
 */
@SpringBootTest(
    classes = [WavesBaseApplication::class],
    properties = [
        "waves.auth.enforce=false",
        "waves.auth.permission-report.enabled=false",
    ],
)
@AutoConfigureMockMvc
@Tag("exchange-rate")
class ExchangeRateControllerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    @DisplayName("分页接口：返回预置汇率，支持币种对与状态过滤，币种大小写不敏感")
    fun listEndpointReturnsSeededRatesWithFilters() {
        mockMvc.perform(get("/api/base/exchange-rates").param("fromCurrency", " jpy "))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.page").value(0))
            .andExpect(jsonPath("$.data.size").value(20))
            .andExpect(jsonPath("$.data.content[0].fromCurrency").value("JPY"))
            .andExpect(jsonPath("$.data.content[0].toCurrency").value("CNY"))
            .andExpect(jsonPath("$.data.content[0].rate").value(0.048))
            .andExpect(jsonPath("$.data.content[0].effectiveDate").value("2026-01-01"))
            .andExpect(jsonPath("$.data.content[0].source").value("SYSTEM_SEED"))
            .andExpect(jsonPath("$.data.content[0].status").value(1))

        mockMvc.perform(get("/api/base/exchange-rates").param("toCurrency", "CNY").param("status", "0"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(0))

        // 越过末页：总记录数不超过 8 条，每页 2 条时第 5 页必然为空
        mockMvc.perform(get("/api/base/exchange-rates").param("size", "2").param("page", "5"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.content").isEmpty())
            .andExpect(jsonPath("$.data.size").value(2))
            .andExpect(jsonPath("$.data.page").value(5))
    }

    @Test
    @DisplayName("解析接口：返回正向、反向倒数与同币种恒等三种结果")
    fun resolveEndpointReturnsForwardInverseAndIdentityRates() {
        mockMvc.perform(
            get("/api/base/exchange-rates/resolve")
                .param("from", "usd")
                .param("to", "CNY")
                .param("asOf", "2026-06-01"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.fromCurrency").value("USD"))
            .andExpect(jsonPath("$.data.toCurrency").value("CNY"))
            .andExpect(jsonPath("$.data.rate").value(7.2))
            .andExpect(jsonPath("$.data.effectiveDate").value("2026-01-01"))
            .andExpect(jsonPath("$.data.asOfDate").value("2026-06-01"))
            .andExpect(jsonPath("$.data.inverted").value(false))
            .andExpect(jsonPath("$.data.source").value("SYSTEM_SEED"))

        mockMvc.perform(get("/api/base/exchange-rates/resolve").param("from", "CNY").param("to", "usd"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.rate").value(0.138889))
            .andExpect(jsonPath("$.data.effectiveDate").value("2026-01-01"))
            // 未传 asOf 时以当天为基准
            .andExpect(jsonPath("$.data.asOfDate").value(LocalDate.now().toString()))
            .andExpect(jsonPath("$.data.inverted").value(true))

        mockMvc.perform(
            get("/api/base/exchange-rates/resolve")
                .param("from", "cny")
                .param("to", "CNY")
                .param("asOf", "2026-12-31"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.rate").value(1))
            .andExpect(jsonPath("$.data.effectiveDate").value("2026-12-31"))
            .andExpect(jsonPath("$.data.asOfDate").value("2026-12-31"))
            .andExpect(jsonPath("$.data.inverted").value(false))
            .andExpect(jsonPath("$.data.source").value("IDENTITY"))
    }

    @Test
    @DisplayName("解析接口：缺参返回 9109，币种不在字典返回 9104，无生效汇率返回 9108")
    fun resolveEndpointReturnsDomainErrorCodes() {
        mockMvc.perform(get("/api/base/exchange-rates/resolve").param("from", "USD"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9109))
            .andExpect(jsonPath("$.message").value("币种代码不能为空"))

        mockMvc.perform(get("/api/base/exchange-rates/resolve").param("from", "USD").param("to", "HKD"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9104))

        mockMvc.perform(get("/api/base/exchange-rates/resolve").param("from", "USD").param("to", "GBP"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9108))
            .andExpect(jsonPath("$.message").value("未找到生效汇率: USD -> GBP (asOf=${LocalDate.now()})"))
    }

    @Test
    @DisplayName("维护接口：新增后可更新，重复唯一键与非法入参返回对应错误码")
    fun createAndUpdateExchangeRateViaHttp() {
        val created = mockMvc.perform(
            post("/api/base/exchange-rates")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"fromCurrency":"usd","toCurrency":"eur","rate":7.5555555,"effectiveDate":"2026-12-20","remark":"联调汇率"}
                    """.trimIndent(),
                ),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").isNumber)
            .andExpect(jsonPath("$.data.fromCurrency").value("USD"))
            .andExpect(jsonPath("$.data.toCurrency").value("EUR"))
            // 超过 6 位小数按 HALF_UP 舍入
            .andExpect(jsonPath("$.data.rate").value(7.555556))
            .andExpect(jsonPath("$.data.effectiveDate").value("2026-12-20"))
            .andExpect(jsonPath("$.data.source").value("MANUAL"))
            .andExpect(jsonPath("$.data.remark").value("联调汇率"))
            .andExpect(jsonPath("$.data.status").value(1))
            .andReturn()
        val id = JsonPath.read<Int>(created.response.contentAsString, "$.data.id")

        mockMvc.perform(
            post("/api/base/exchange-rates")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fromCurrency":"USD","toCurrency":"EUR","rate":7.6,"effectiveDate":"2026-12-20"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9109))

        mockMvc.perform(
            post("/api/base/exchange-rates")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fromCurrency":"USD","toCurrency":"EUR","rate":0,"effectiveDate":"2026-12-21"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9109))

        mockMvc.perform(
            post("/api/base/exchange-rates")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fromCurrency":"USD","toCurrency":"HKD","rate":7.8,"effectiveDate":"2026-12-21"}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9104))

        mockMvc.perform(
            put("/api/base/exchange-rates/$id")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"rate":7.6,"effectiveDate":"2026-12-21","status":0}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.id").value(id))
            .andExpect(jsonPath("$.data.fromCurrency").value("USD"))
            .andExpect(jsonPath("$.data.toCurrency").value("EUR"))
            .andExpect(jsonPath("$.data.rate").value(7.6))
            .andExpect(jsonPath("$.data.effectiveDate").value("2026-12-21"))
            .andExpect(jsonPath("$.data.source").value("MANUAL"))
            .andExpect(jsonPath("$.data.remark").isEmpty())
            .andExpect(jsonPath("$.data.status").value(0))

        mockMvc.perform(
            get("/api/base/exchange-rates")
                .param("fromCurrency", "USD")
                .param("toCurrency", "EUR")
                .param("status", "0"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.content[0].id").value(id))

        mockMvc.perform(
            put("/api/base/exchange-rates/9999999")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"rate":7.6}"""),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(9108))
    }

    @Test
    @DisplayName("四个接口均显式声明了对应的汇率权限")
    fun endpointsDeclareExchangeRatePermissions() {
        // 排除编译器与 JaCoCo agent 注入的合成方法（如 resolve$default、$jacocoInit）
        val requiredByEndpoint = ExchangeRateController::class.java.declaredMethods
            .filterNot { it.isSynthetic }
            .associate { method -> method.name to method.getAnnotation(RequirePermission::class.java)?.value?.toList() }

        // 任一接口漏标注解时对应值为 null，断言直接失败
        assertThat(requiredByEndpoint.keys).containsExactlyInAnyOrder("list", "resolve", "create", "update")
        assertThat(requiredByEndpoint.values).doesNotContainNull()
        assertThat(requiredByEndpoint["list"]).containsExactly(BaseDomainPermission.EXCHANGE_RATE_READ)
        assertThat(requiredByEndpoint["resolve"]).containsExactly(BaseDomainPermission.EXCHANGE_RATE_READ)
        assertThat(requiredByEndpoint["create"]).containsExactly(BaseDomainPermission.EXCHANGE_RATE_WRITE)
        assertThat(requiredByEndpoint["update"]).containsExactly(BaseDomainPermission.EXCHANGE_RATE_WRITE)
    }
}
