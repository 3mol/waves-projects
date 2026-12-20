package cc.miaooo.waves.logistics.client

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentBoxDto
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentClientResponse
import cc.miaooo.waves.logistics.client.dto.ShipmentClientResponse
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.cloud.openfeign.FeignClient
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestMapping
import java.math.BigDecimal
import kotlin.reflect.KClass
import kotlin.reflect.full.memberProperties

/**
 * logistics-client 契约快照（#26）：order（包裹交接建运单）/ transfer（多包裹发运）
 * 经此 Feign 接口创建运单，此前 0 测试。守护 Feign 路径、DTO 字段集合与序列化形状。
 */
class LogisticsClientContractTest {

    private val mapper = jacksonObjectMapper()

    // ---- 1. Feign 接口契约 ----

    @Test
    fun `feign client targets waves-logistics`() {
        val feign = LogisticsFeignClient::class.java.getAnnotation(FeignClient::class.java)
        assertThat(feign).isNotNull
        assertThat(feign.name).isEqualTo("waves-logistics")
    }

    @Test
    fun `endpoint method set is exactly the documented contract`() {
        val methods = LogisticsFeignClient::class.java.declaredMethods.associateBy { it.name }

        assertThat(methods.keys).containsExactlyInAnyOrder(
            "createShipment",
            "listByPackage",
            "createMultiPackageShipment",
        )
        assertThatEndpoint(methods, "createShipment", RequestMethod.POST, "/api/shipment")
        assertThatEndpoint(methods, "listByPackage", RequestMethod.GET, "/api/shipment/by-package/{packageCode}")
        assertThatEndpoint(methods, "createMultiPackageShipment", RequestMethod.POST, "/api/multi-package-shipment")
    }

    // ---- 2. DTO 字段快照 ----

    @Test
    fun `dto field names match the logistics service contract`() {
        assertThatFieldNames(
            CreateShipmentRequest::class,
            listOf(
                "shipmentCode", "packageCode", "channelCode",
                "destinationCountry", "destinationZone", "logisticsAttributes", "weight",
            ),
        )
        assertThatFieldNames(
            ShipmentClientResponse::class,
            listOf("id", "shipmentCode", "packageCode", "channelCode", "trackingNo", "status", "freight"),
        )
        assertThatFieldNames(
            CreateMultiPackageShipmentRequest::class,
            listOf(
                "shipmentCode", "boxes", "destinationWarehouseCode", "channelCode",
                "destinationCountry", "destinationZone", "weight", "logisticsAttributes",
            ),
        )
        assertThatFieldNames(
            MultiPackageShipmentBoxDto::class,
            listOf("boxCode", "transferOrderCode", "items"),
        )
        assertThatFieldNames(
            MultiPackageShipmentClientResponse::class,
            listOf("shipmentCode", "trackingNo"),
        )
    }

    // ---- 3. 序列化 round-trip（含嵌套 box/items 与可空 weight） ----

    @Test
    fun `dto instances round-trip through json`() {
        val single = CreateShipmentRequest(
            shipmentCode = "SH-1", packageCode = "PKG-1", channelCode = "CH-1",
            destinationCountry = "US", destinationZone = "北美",
            logisticsAttributes = listOf("普货", "带电"), weight = BigDecimal("1.25"),
        )
        val multi = CreateMultiPackageShipmentRequest(
            shipmentCode = "MSH-1",
            boxes = listOf(
                MultiPackageShipmentBoxDto("BOX-1", "TO-1", listOf(SkuQty("SKU-1", 3), SkuQty("SKU-2", 5))),
                MultiPackageShipmentBoxDto("BOX-2", "TO-1", listOf(SkuQty("SKU-3", 1))),
            ),
            destinationWarehouseCode = "WH-2", channelCode = "CH-2",
            destinationCountry = "US", destinationZone = "北美",
        )

        listOf(single, multi).forEach { original ->
            val json = mapper.writeValueAsString(original)
            @Suppress("UNCHECKED_CAST")
            val roundTripped = mapper.readValue(json, original::class.java as Class<Any>)
            assertThat(roundTripped).isEqualTo(original)
        }
    }

    @Test
    fun `nullable weight survives round-trip as explicit null`() {
        val request = CreateShipmentRequest(
            shipmentCode = "SH-2", packageCode = "PKG-2", channelCode = "CH-1",
            destinationCountry = "US", destinationZone = "北美", weight = null,
        )
        val json = mapper.readTree(mapper.writeValueAsString(request))

        assertThat(json.get("weight").isNull).isTrue
        assertThat(mapper.readValue(mapper.writeValueAsString(request), CreateShipmentRequest::class.java))
            .isEqualTo(request)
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
