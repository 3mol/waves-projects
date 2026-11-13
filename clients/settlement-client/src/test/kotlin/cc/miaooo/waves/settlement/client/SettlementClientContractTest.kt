package cc.miaooo.waves.settlement.client

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.settlement.client.dto.CreateSettlementItemRequest
import cc.miaooo.waves.settlement.client.dto.SettlementItemClientResponse
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestMapping
import java.math.BigDecimal
import java.time.LocalDateTime
import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties

/**
 * settlement-client 契约快照（#26）：purchase/settlement 事件消费方经此 Feign 接口
 * 创建应收应付明细，此前 0 测试。守护 Feign 路径、DTO 字段集合与序列化形状
 * （含 LocalDateTime billedAt 与三枚 waves-common 枚举）。
 */
class SettlementClientContractTest {

    /** 消费方 ObjectMapper 惯例：JavaTimeModule + ISO-8601 字符串。 */
    private val mapper = jacksonObjectMapper()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    // ---- 1. Feign 接口契约 ----

    @Test
    fun `feign client targets waves-settlement`() {
        val feign = SettlementFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertThat(feign).isNotNull
        assertThat(feign.name).isEqualTo("waves-settlement")
    }

    @Test
    fun `endpoint method set is exactly the documented contract`() {
        val methods = SettlementFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(methods.keys).containsExactly("createItem")
        assertThatEndpoint(methods, "createItem", RequestMethod.POST, "/api/settlement-item")
    }

    // ---- 2. DTO 字段快照 ----

    @Test
    fun `dto field names match the settlement service contract`() {
        assertThatFieldNames(
            CreateSettlementItemRequest::class,
            listOf(
                "itemCode", "direction", "counterpartyType", "counterpartyCode",
                "sourceType", "sourceCode", "amount", "quantity", "unitPrice", "remark",
            ),
        )
        assertThatFieldNames(
            SettlementItemClientResponse::class,
            listOf(
                "id", "itemCode", "direction", "counterpartyType", "counterpartyCode",
                "sourceType", "sourceCode", "amount", "quantity", "unitPrice",
                "remark", "settlementOrderCode", "billedAt",
            ),
        )
    }

    // ---- 3. 序列化 round-trip ----

    @Test
    fun `dto instances round-trip through json`() {
        val request = CreateSettlementItemRequest(
            itemCode = "SI-1",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = SettlementSourceType.PURCHASE_INBOUND,
            sourceCode = "IB-1",
            amount = BigDecimal("1200.50"),
            quantity = BigDecimal("10"),
            unitPrice = BigDecimal("120.05"),
            remark = "测试明细",
        )
        val response = SettlementItemClientResponse(
            id = 7,
            itemCode = "SI-1",
            direction = SettlementDirection.RECEIVABLE,
            counterpartyType = CounterpartyType.CUSTOMER,
            counterpartyCode = "CUS-1",
            sourceType = SettlementSourceType.SALES_ORDER,
            sourceCode = "SO-1",
            amount = BigDecimal("99.99"),
            quantity = null,
            unitPrice = null,
            remark = null,
            settlementOrderCode = "SO-STL-1",
            billedAt = LocalDateTime.of(2026, 11, 13, 10, 30, 0),
        )

        listOf(request, response).forEach { original ->
            val json = mapper.writeValueAsString(original)
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(json, original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }
    }

    @Test
    fun `enums serialize by name for cross-service consumers`() {
        val request = CreateSettlementItemRequest(
            itemCode = "SI-2",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = "SUP-1",
            sourceType = SettlementSourceType.PURCHASE_INBOUND,
            sourceCode = "IB-1",
            amount = BigDecimal.ONE,
        )
        val json = mapper.readTree(mapper.writeValueAsString(request))

        assertThat(json.get("direction").asText()).isEqualTo("PAYABLE")
        assertThat(json.get("counterpartyType").asText()).isEqualTo("SUPPLIER")
        assertThat(json.get("sourceType").asText()).isEqualTo("PURCHASE_INBOUND")
    }
}

private fun assertThatEndpoint(
    methods: Map<String, java.lang.reflect.Method>,
    name: String,
    httpMethod: RequestMethod,
    path: String,
) {
    val mapping = AnnotatedElementUtils.findMergedAnnotation(methods[name], RequestMapping::class.java)
    assertThat(mapping).isNotNull
    assertThat(mapping.method.single()).isEqualTo(httpMethod)
    assertThat(mapping.path.single()).isEqualTo(path)
}

private fun assertThatFieldNames(dto: KClass<*>, expected: List<String>) {
    assertThat(dto.memberProperties.map { it.name })
        .containsExactlyInAnyOrderElementsOf(expected)
}
