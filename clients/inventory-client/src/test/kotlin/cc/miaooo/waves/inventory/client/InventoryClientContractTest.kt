package cc.miaooo.waves.inventory.client

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto
import cc.miaooo.waves.inventory.client.dto.InventoryClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestMapping
import java.math.BigDecimal
import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties

/**
 * inventory-client 契约快照（#26）：purchase/order/transfer 等服务经此 Feign 接口
 * 操作库存单据，此前 0 测试。守护 Feign 路径/参数注解、DTO 字段集合与序列化形状。
 */
class InventoryClientContractTest {

    private val mapper = jacksonObjectMapper()

    // ---- 1. Feign 接口契约 ----

    @Test
    fun `feign client targets waves-inventory`() {
        val feign = InventoryFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertThat(feign).isNotNull
        assertThat(feign.name).isEqualTo("waves-inventory")
    }

    @Test
    fun `endpoint method set is exactly the documented contract`() {
        val methods = InventoryFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(methods.keys).containsExactlyInAnyOrder(
            "listWarehouses", "getWarehouseByCode", "listBySku", "getInventory",
            "createInboundOrder", "confirmInboundOrder", "createOutboundOrder",
            "getOutboundOrderByCode", "confirmOutboundOrder",
            "confirmPartialOutboundOrder", "cancelOutboundOrder",
        )
        assertThatEndpoint(methods, "listWarehouses", RequestMethod.GET, "/api/warehouse")
        assertThatEndpoint(methods, "getWarehouseByCode", RequestMethod.GET, "/api/warehouse/code/{code}")
        assertThatEndpoint(methods, "listBySku", RequestMethod.GET, "/api/inventory/by-sku/{skuCode}")
        assertThatEndpoint(methods, "getInventory", RequestMethod.GET, "/api/inventory/{warehouseCode}/{skuCode}")
        assertThatEndpoint(methods, "createInboundOrder", RequestMethod.POST, "/api/inbound-order")
        assertThatEndpoint(methods, "confirmInboundOrder", RequestMethod.PUT, "/api/inbound-order/code/{code}/confirm")
        assertThatEndpoint(methods, "createOutboundOrder", RequestMethod.POST, "/api/outbound-order")
        assertThatEndpoint(methods, "getOutboundOrderByCode", RequestMethod.GET, "/api/outbound-order/code/{code}")
        assertThatEndpoint(methods, "confirmOutboundOrder", RequestMethod.PUT, "/api/outbound-order/code/{code}/confirm")
        assertThatEndpoint(
            methods, "confirmPartialOutboundOrder",
            RequestMethod.PUT, "/api/outbound-order/code/{code}/confirm-partial",
        )
        assertThatEndpoint(methods, "cancelOutboundOrder", RequestMethod.PUT, "/api/outbound-order/code/{code}/cancel")
    }

    @Test
    fun `path variables are explicitly named`() {
        val methods = InventoryFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(pathVariableNames(methods["getWarehouseByCode"]!!)).containsExactly("code")
        assertThat(pathVariableNames(methods["listBySku"]!!)).containsExactly("skuCode")
        assertThat(pathVariableNames(methods["getInventory"]!!)).containsExactly("warehouseCode", "skuCode")
        assertThat(pathVariableNames(methods["confirmInboundOrder"]!!)).containsExactly("code")
        assertThat(pathVariableNames(methods["confirmPartialOutboundOrder"]!!)).containsExactly("code")
    }

    // ---- 2. DTO 字段快照 ----

    @Test
    fun `dto field names match the inventory service contract`() {
        assertThatFieldNames(
            WarehouseClientResponse::class,
            listOf("id", "code", "name", "type", "status"),
        )
        assertThatFieldNames(
            InventoryClientResponse::class,
            listOf("id", "warehouseCode", "skuCode", "availableQty", "lockedQty", "inTransitQty", "unavailableQty", "totalQty"),
        )
        assertThatFieldNames(
            CreateInboundOrderRequest::class,
            listOf("inboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "items"),
        )
        assertThatFieldNames(
            InboundOrderItemDto::class,
            listOf("skuCode", "quantity", "unitCostBase", "totalCostBase", "currencyCode", "exchangeRate"),
        )
        assertThatFieldNames(
            CreateOutboundOrderRequest::class,
            listOf("outboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "items"),
        )
        assertThatFieldNames(
            OutboundOrderItemDto::class,
            listOf("skuCode", "quantity", "unitCostBase", "totalCostBase", "currencyCode", "exchangeRate"),
        )
        assertThatFieldNames(
            InboundOrderClientResponse::class,
            listOf("id", "inboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "status", "items"),
        )
        assertThatFieldNames(
            OutboundOrderClientResponse::class,
            listOf("id", "outboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "status", "items"),
        )
        assertThatFieldNames(
            ConfirmPartialRequest::class,
            listOf("items", "shipmentCode", "destinationWarehouseCode"),
        )
    }

    // ---- 3. 序列化 round-trip ----

    @Test
    fun `dto instances round-trip through json`() {
        val warehouse = WarehouseClientResponse(id = 1, code = "WH-1", name = "主仓", type = "SELF_OWNED", status = 1)
        val inventory = InventoryClientResponse(
            id = 2, warehouseCode = "WH-1", skuCode = "SKU-1",
            availableQty = 10, lockedQty = 3, inTransitQty = 2, unavailableQty = 1, totalQty = 16,
        )
        val inbound = CreateInboundOrderRequest(
            inboundOrderCode = "IB-1", warehouseCode = "WH-1", sourceType = "MANUAL", sourceCode = "SRC-1",
            items = listOf(InboundOrderItemDto("SKU-1", 10)),
        )
        val outbound = CreateOutboundOrderRequest(
            outboundOrderCode = "OB-1", warehouseCode = "WH-1", sourceType = "SALES_ORDER", sourceCode = "SO-1",
            items = listOf(OutboundOrderItemDto("SKU-1", 5)),
        )

        listOf(warehouse, inventory, inbound, outbound).forEach { original ->
            val json = mapper.writeValueAsString(original)
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(json, original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }
    }

    @Test
    @DisplayName("按老写法 (skuCode, quantity) 位置参数构造的行项目，成本字段全部为 null")
    fun positionalConstructionLeavesCostFieldsNull() {
        val inboundItem = InboundOrderItemDto("SKU-1", 10)
        val outboundItem = OutboundOrderItemDto("SKU-1", 5)

        assertThat(inboundItem).isEqualTo(
            InboundOrderItemDto(skuCode = "SKU-1", quantity = 10, unitCostBase = null, totalCostBase = null, currencyCode = null, exchangeRate = null),
        )
        assertThat(outboundItem.unitCostBase).isNull()
        assertThat(outboundItem.totalCostBase).isNull()
        assertThat(outboundItem.currencyCode).isNull()
        assertThat(outboundItem.exchangeRate).isNull()
        assertThat(ConfirmPartialRequest(listOf(SkuQty("SKU-1", 5)))).isEqualTo(
            ConfirmPartialRequest(items = listOf(SkuQty("SKU-1", 5)), shipmentCode = null, destinationWarehouseCode = null),
        )
    }

    @Test
    @DisplayName("旧版精简 JSON（不含成本与调拨字段）可正常反序列化，新增字段回退为 null")
    fun legacyJsonWithoutNewFieldsDeserializes() {
        // 升级前 purchase / order / transfer 发出的请求形状，以及 waves-inventory 返回的响应形状
        val legacyInbound = mapper.readValue(
            """
            {"inboundOrderCode":"IB-1","warehouseCode":"WH-1","sourceType":"MANUAL","sourceCode":"SRC-1",
             "items":[{"skuCode":"SKU-1","quantity":10}]}
            """.trimIndent(),
            CreateInboundOrderRequest::class.java,
        )
        assertThat(legacyInbound.items).containsExactly(InboundOrderItemDto("SKU-1", 10))

        val legacyOutbound = mapper.readValue(
            """
            {"outboundOrderCode":"OB-1","warehouseCode":"WH-1","sourceType":"SALES_ORDER","sourceCode":"SO-1",
             "items":[{"skuCode":"SKU-1","quantity":5}]}
            """.trimIndent(),
            CreateOutboundOrderRequest::class.java,
        )
        assertThat(legacyOutbound.items).containsExactly(OutboundOrderItemDto("SKU-1", 5))

        val legacyInboundResponse = mapper.readValue(
            """
            {"id":7,"inboundOrderCode":"IB-1","warehouseCode":"WH-1","sourceType":"MANUAL","sourceCode":"SRC-1",
             "status":"CONFIRMED","items":[{"skuCode":"SKU-1","quantity":10}]}
            """.trimIndent(),
            InboundOrderClientResponse::class.java,
        )
        assertThat(legacyInboundResponse.status).isEqualTo("CONFIRMED")
        assertThat(legacyInboundResponse.items.single()).isEqualTo(InboundOrderItemDto("SKU-1", 10))

        val legacyOutboundResponse = mapper.readValue(
            """
            {"id":8,"outboundOrderCode":"OB-1","warehouseCode":"WH-1","sourceType":"SALES_ORDER","sourceCode":"SO-1",
             "status":"CONFIRMED","items":[{"skuCode":"SKU-1","quantity":5}]}
            """.trimIndent(),
            OutboundOrderClientResponse::class.java,
        )
        assertThat(legacyOutboundResponse.items.single()).isEqualTo(OutboundOrderItemDto("SKU-1", 5))

        val legacyPartial = mapper.readValue("""{"items":[{"skuCode":"SKU-1","quantity":6}]}""", ConfirmPartialRequest::class.java)
        assertThat(legacyPartial).isEqualTo(ConfirmPartialRequest(listOf(SkuQty("SKU-1", 6))))
    }

    @Test
    @DisplayName("携带成本与调拨字段的请求和响应可无损 JSON 往返")
    fun costAndTransferFieldsRoundTrip() {
        val inboundItem = InboundOrderItemDto(
            skuCode = "SKU-1", quantity = 100,
            unitCostBase = BigDecimal("100.123456"), totalCostBase = BigDecimal("10012.3456"), currencyCode = "CNY", exchangeRate = BigDecimal("1.000000"),
        )
        val outboundItem = OutboundOrderItemDto(
            skuCode = "SKU-1", quantity = 30,
            unitCostBase = BigDecimal("98.500000"), totalCostBase = BigDecimal("2955.0000"), currencyCode = "USD", exchangeRate = BigDecimal("7.200000"),
        )
        val partial = ConfirmPartialRequest(
            items = listOf(SkuQty("SKU-1", 6)),
            shipmentCode = "MPS-1",
            destinationWarehouseCode = "WH-2",
        )
        val carriers = listOf(
            CreateInboundOrderRequest("IB-1", "WH-1", "PURCHASE_RECEIVE", "RO-1", listOf(inboundItem)),
            CreateOutboundOrderRequest("OB-1", "WH-1", "PURCHASE_RETURN", "PR-1", listOf(outboundItem)),
            InboundOrderClientResponse(7L, "IB-1", "WH-1", "PURCHASE_RECEIVE", "RO-1", "CONFIRMED", listOf(inboundItem)),
            OutboundOrderClientResponse(8L, "OB-1", "WH-1", "PURCHASE_RETURN", "PR-1", "CONFIRMED", listOf(outboundItem)),
            partial,
        )

        carriers.forEach { original ->
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(mapper.writeValueAsString(original), original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }

        // 新字段的 JSON 名称即驼峰字段名，waves-inventory 后续接入成本列时按名对齐
        val json = mapper.readTree(mapper.writeValueAsString(partial))
        assertThat(json["shipmentCode"].asText()).isEqualTo("MPS-1")
        assertThat(json["destinationWarehouseCode"].asText()).isEqualTo("WH-2")
        val itemJson = mapper.readTree(mapper.writeValueAsString(inboundItem))
        assertThat(itemJson["unitCostBase"].decimalValue()).isEqualByComparingTo("100.123456")
        assertThat(itemJson["totalCostBase"].decimalValue()).isEqualByComparingTo("10012.3456")
        assertThat(itemJson["currencyCode"].asText()).isEqualTo("CNY")
        assertThat(itemJson["exchangeRate"].decimalValue()).isEqualByComparingTo("1")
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

private fun pathVariableNames(method: java.lang.reflect.Method): List<String> =
    method.parameters.mapNotNull { it.getAnnotation(PathVariable::class.java)?.value }
        .also { assertThat(it).isNotEmpty }

private fun assertThatFieldNames(dto: KClass<*>, expected: List<String>) {
    assertThat(dto.memberProperties.map { it.name })
        .containsExactlyInAnyOrderElementsOf(expected)
}
