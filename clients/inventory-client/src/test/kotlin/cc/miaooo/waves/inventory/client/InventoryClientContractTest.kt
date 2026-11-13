package cc.miaooo.waves.inventory.client

import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.InventoryClientResponse
import cc.miaooo.waves.inventory.client.dto.OutboundOrderClientResponse
import cc.miaooo.waves.inventory.client.dto.WarehouseClientResponse
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestMapping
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
            "getWarehouseByCode", "getInventory", "createInboundOrder", "confirmInboundOrder",
            "createOutboundOrder", "getOutboundOrderByCode", "confirmOutboundOrder",
            "confirmPartialOutboundOrder", "cancelOutboundOrder",
        )
        assertThatEndpoint(methods, "getWarehouseByCode", RequestMethod.GET, "/api/warehouse/code/{code}")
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
            cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto::class,
            listOf("skuCode", "quantity"),
        )
        assertThatFieldNames(
            CreateOutboundOrderRequest::class,
            listOf("outboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "items"),
        )
        assertThatFieldNames(
            cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto::class,
            listOf("skuCode", "quantity"),
        )
        assertThatFieldNames(
            InboundOrderClientResponse::class,
            listOf("id", "inboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "status", "items"),
        )
        assertThatFieldNames(
            OutboundOrderClientResponse::class,
            listOf("id", "outboundOrderCode", "warehouseCode", "sourceType", "sourceCode", "status", "items"),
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
            items = listOf(cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto("SKU-1", 10)),
        )
        val outbound = CreateOutboundOrderRequest(
            outboundOrderCode = "OB-1", warehouseCode = "WH-1", sourceType = "SALES_ORDER", sourceCode = "SO-1",
            items = listOf(cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto("SKU-1", 5)),
        )

        listOf(warehouse, inventory, inbound, outbound).forEach { original ->
            val json = mapper.writeValueAsString(original)
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(json, original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }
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
