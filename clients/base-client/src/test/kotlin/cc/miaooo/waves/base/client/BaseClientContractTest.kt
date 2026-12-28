package cc.miaooo.waves.base.client

import cc.miaooo.waves.base.client.dto.DictOptionClientResponse
import cc.miaooo.waves.base.client.dto.DictValidationClientResponse
import cc.miaooo.waves.base.client.dto.ExchangeRateClientResponse
import cc.miaooo.waves.base.client.dto.ResolvedExchangeRateClientResponse
import cc.miaooo.waves.base.client.dto.ShopClientResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.enum.ExchangeRateSource
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import java.math.BigDecimal
import java.time.LocalDate

class BaseClientContractTest {

    private val json = jacksonObjectMapper()

    @Test
    fun verifyDictClientAnnotations() {
        val client = BaseDictFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertNotNull(client)
        assertEquals("waves-base", client.name)
        assertEquals("baseDictFeignClient", client.contextId)

        val optionsMethod = BaseDictFeignClient::class.java.getDeclaredMethod("listOptions", String::class.java)
        val optionsPath = optionsMethod.getAnnotation(GetMapping::class.java).value.single()
        assertEquals("/api/base/dicts/{typeCode}/options", optionsPath)
        assertEquals("typeCode", optionsMethod.parameters[0].getAnnotation(PathVariable::class.java).value)

        val validateMethod = BaseDictFeignClient::class.java.getDeclaredMethod(
            "validateCodes",
            String::class.java,
            List::class.java,
        )
        val validatePath = validateMethod.getAnnotation(GetMapping::class.java).value.single()
        assertEquals("/api/base/dicts/{typeCode}/validate", validatePath)
        assertEquals("typeCode", validateMethod.parameters[0].getAnnotation(PathVariable::class.java).value)
        assertEquals("codes", validateMethod.parameters[1].getAnnotation(RequestParam::class.java).value)
    }

    @Test
    fun verifyShopClientAnnotations() {
        val client = BaseShopFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertNotNull(client)
        assertEquals("waves-base", client.name)
        assertEquals("baseShopFeignClient", client.contextId)

        val byCodeMethod = BaseShopFeignClient::class.java.getDeclaredMethod("getByShopCode", String::class.java)
        assertEquals("/api/base/shops/{shopCode}", byCodeMethod.getAnnotation(GetMapping::class.java).value.single())
        assertEquals("shopCode", byCodeMethod.parameters[0].getAnnotation(PathVariable::class.java).value)

        val activeMethod = BaseShopFeignClient::class.java.getDeclaredMethod("listActiveShops")
        assertEquals("/api/base/shops/active", activeMethod.getAnnotation(GetMapping::class.java).value.single())
    }

    @Test
    fun verifyDtoJsonSerialization() {
        val option = DictOptionClientResponse(code = "US", label = "United States")
        val decodedOption = json.readValue(json.writeValueAsString(option), DictOptionClientResponse::class.java)
        assertEquals(option, decodedOption)

        val check = DictValidationClientResponse(
            typeCode = "COUNTRY_CODE",
            valid = false,
            invalidCodes = listOf("ZZ"),
        )
        val decodedCheck = json.readValue(json.writeValueAsString(check), DictValidationClientResponse::class.java)
        assertEquals(check, decodedCheck)
        assertFalse(decodedCheck.valid)

        val shop = ShopClientResponse(
            id = 10L,
            shopCode = "AMZ-US-01",
            shopName = "Amazon US Store",
            salesPlatform = SalesPlatform.AMAZON,
            countryCode = "US",
            status = 1,
        )
        val decodedShop = json.readValue(json.writeValueAsString(shop), ShopClientResponse::class.java)
        assertEquals(shop, decodedShop)

        val medusaShop = ShopClientResponse(
            id = 11L,
            shopCode = "MEDUSA",
            shopName = "Medusa Store",
            salesPlatform = SalesPlatform.INDEPENDENT,
            countryCode = "US",
            status = 1,
            secretConfig = ShopSecretConfig(
                authorized = true,
                secret = MedusaPlatformSecret(secretApiKey = "sk_a****9z", baseUrl = "http://localhost:9000"),
            ),
        )
        val decodedMedusaShop = json.readValue(json.writeValueAsString(medusaShop), ShopClientResponse::class.java)
        assertEquals(medusaShop, decodedMedusaShop)
    }

    @Test
    @DisplayName("BaseExchangeRateFeignClient：name、contextId、url、解析接口路径、参数注解及 asOf 的 ISO 日期格式")
    fun verifyExchangeRateClientAnnotations() {
        val client = BaseExchangeRateFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertNotNull(client)
        assertEquals("waves-base", client.name)
        assertEquals("baseExchangeRateFeignClient", client.contextId)
        assertEquals("\${base.service.url:http://waves-base:8080}", client.url)

        val method = BaseExchangeRateFeignClient::class.java.getDeclaredMethod(
            "resolveRate",
            String::class.java,
            String::class.java,
            LocalDate::class.java,
        )
        assertEquals("/api/base/exchange-rates/resolve", method.getAnnotation(GetMapping::class.java).value.single())
        assertEquals(ResponseDto::class.java, method.returnType)

        val (from, to, asOf) = method.parameters
        assertEquals("from", from.getAnnotation(RequestParam::class.java).value)
        assertEquals("to", to.getAnnotation(RequestParam::class.java).value)
        assertEquals("asOf", asOf.getAnnotation(RequestParam::class.java).name)
        assertFalse(asOf.getAnnotation(RequestParam::class.java).required)
        // 缺少该注解时 OpenFeign 按 JVM 默认区域设置序列化日期（见 BaseExchangeRateFeignClientWireTest）
        assertEquals(DateTimeFormat.ISO.DATE, asOf.getAnnotation(DateTimeFormat::class.java).iso)
    }

    @Test
    @DisplayName("base-client 内三个 Feign 客户端指向同一服务且 contextId 互不重复")
    fun feignClientContextIdsAreUnique() {
        val feignClients = listOf(BaseDictFeignClient::class.java, BaseShopFeignClient::class.java, BaseExchangeRateFeignClient::class.java)
            .map { it.getAnnotation(FeignClient::class.java) }

        assertEquals(listOf("waves-base", "waves-base", "waves-base"), feignClients.map { it.name })
        assertEquals(feignClients.size, feignClients.map { it.contextId }.distinct().size)
    }

    @Test
    @DisplayName("汇率 DTO 可解码 waves-base 的真实响应报文，金额精度与日期无损且可往返")
    fun verifyExchangeRateDtoJsonDecoding() {
        val json = jacksonObjectMapper().findAndRegisterModules()

        // GET /api/base/exchange-rates/resolve?from=USD&to=CNY&asOf=2026-06-01 的实际响应 data
        val resolved = json.readValue(
            """
            {"fromCurrency":"USD","toCurrency":"CNY","rate":7.200000,"effectiveDate":"2026-01-01",
             "asOfDate":"2026-06-01","inverted":false,"source":"SYSTEM_SEED"}
            """.trimIndent(),
            ResolvedExchangeRateClientResponse::class.java,
        )
        assertEquals(
            ResolvedExchangeRateClientResponse(
                fromCurrency = "USD", toCurrency = "CNY", rate = BigDecimal("7.200000"),
                effectiveDate = LocalDate.of(2026, 1, 1), asOfDate = LocalDate.of(2026, 6, 1),
                inverted = false, source = ExchangeRateSource.SYSTEM_SEED,
            ),
            resolved,
        )

        // GET /api/base/exchange-rates 列表元素的实际响应形状
        val rate = json.readValue(
            """
            {"id":8,"fromCurrency":"USD","toCurrency":"EUR","rate":7.123457,"effectiveDate":"2026-02-01",
             "source":"MANUAL","remark":"PG 验证","status":1}
            """.trimIndent(),
            ExchangeRateClientResponse::class.java,
        )
        assertEquals(
            ExchangeRateClientResponse(
                id = 8L, fromCurrency = "USD", toCurrency = "EUR", rate = BigDecimal("7.123457"),
                effectiveDate = LocalDate.of(2026, 2, 1), source = ExchangeRateSource.MANUAL, remark = "PG 验证", status = 1,
            ),
            rate,
        )

        // 预置汇率的 remark 为 null
        val seedRate = json.readValue(
            """
            {"id":1,"fromCurrency":"CNY","toCurrency":"CNY","rate":1.000000,"effectiveDate":"2026-01-01",
             "source":"SYSTEM_SEED","remark":null,"status":1}
            """.trimIndent(),
            ExchangeRateClientResponse::class.java,
        )
        assertNotNull(seedRate.id)
        assertNull(seedRate.remark)

        listOf(resolved, rate, seedRate).forEach { original ->
            assertEquals(original, json.readValue(json.writeValueAsString(original), original::class.java))
        }
    }
}
