package cc.miaooo.waves.test.integration

import cc.miaooo.waves.test.common.FreightResponse
import cc.miaooo.waves.test.common.FreightTemplateResponse
import cc.miaooo.waves.test.common.LogisticsChannelResponse
import cc.miaooo.waves.test.common.ServiceUrls
import cc.miaooo.waves.test.common.ShipmentEventResponse
import cc.miaooo.waves.test.common.ShipmentResponse
import cc.miaooo.waves.test.common.TestClient
import cc.miaooo.waves.test.common.TestFixture
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@Tag("integration")
class LogisticsE2ETest {

    private val logistics = TestClient(ServiceUrls.LOGISTICS)
    private val fixture = TestFixture()

    @Test
    fun `create channel, query and list`() {
        val prefix = "LogCh"
        val code = fixture.createChannel(prefix, attrs = listOf("普货", "带电"), carrier = "DHL")

        val fetched = logistics.get<LogisticsChannelResponse>("/api/logistics-channel/code/$code")
        assertThat(fetched.carrier).isEqualTo("DHL")
        assertThat(fetched.supportedLogisticsAttributes).containsExactly("普货", "带电")
        assertThat(fetched.enabled).isTrue()

        val list = logistics.get<Array<LogisticsChannelResponse>>("/api/logistics-channel")
        assertThat(list.map { it.code }).contains(code)
    }

    @Test
    fun `duplicate channel code fails with 6002`() {
        val prefix = "LogChDup"
        val code = fixture.createChannel(prefix)

        assertThatThrownBy {
            logistics.post<LogisticsChannelResponse>(
                "/api/logistics-channel",
                mapOf(
                    "code" to code,
                    "name" to "dup",
                    "carrier" to "YTO",
                    "type" to "INTERNATIONAL_EXPRESS",
                    "supportedLogisticsAttributes" to emptyList<String>(),
                    "enabled" to true
                )
            )
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6002")
    }

    @Test
    fun `freight calc uses first weight only when under threshold`() {
        val prefix = "LogFrt1"
        val channel = fixture.createChannel(prefix)
        fixture.createFreightTemplate(prefix, channel)

        val resp = logistics.post<FreightResponse>(
            "/api/freight/calculate",
            mapOf("channelCode" to channel, "destinationZone" to "北美", "weight" to BigDecimal("0.3"))
        )
        assertThat(resp.freight).isEqualByComparingTo("80.00")
    }

    @Test
    fun `freight calc applies additional weight tier`() {
        val prefix = "LogFrt2"
        val channel = fixture.createChannel(prefix)
        fixture.createFreightTemplate(prefix, channel)

        // 1.2kg = 0.5 first + 0.7 over → 2 additional units (ceil(0.7/0.5)=2)
        val resp = logistics.post<FreightResponse>(
            "/api/freight/calculate",
            mapOf("channelCode" to channel, "destinationZone" to "北美", "weight" to BigDecimal("1.2"))
        )
        // 80 + 2*25 = 130
        assertThat(resp.freight).isEqualByComparingTo("130.00")
    }

    @Test
    fun `freight calc without template fails with 6009`() {
        val prefix = "LogFrtNone"
        val channel = fixture.createChannel(prefix)
        // No template created for this zone

        assertThatThrownBy {
            logistics.post<FreightResponse>(
                "/api/freight/calculate",
                mapOf("channelCode" to channel, "destinationZone" to "未知区域", "weight" to BigDecimal("1.0"))
            )
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6009")
    }

    @Test
    fun `duplicate channel-zone template fails with 6011`() {
        val prefix = "LogFtDup"
        val channel = fixture.createChannel(prefix)
        fixture.createFreightTemplate(prefix, channel, zone = "欧洲")

        assertThatThrownBy {
            logistics.post<FreightTemplateResponse>(
                "/api/freight-template",
                mapOf(
                    "code" to "FT-OTHER-$prefix",
                    "channelCode" to channel,
                    "destinationZone" to "欧洲",
                    "firstWeight" to BigDecimal("1.0"),
                    "firstWeightPrice" to BigDecimal("120"),
                    "additionalWeight" to BigDecimal("0.5"),
                    "additionalWeightPrice" to BigDecimal("35")
                )
            )
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6011")
    }

    @Test
    fun `create shipment auto-calculates freight and generates tracking no`() {
        val prefix = "LogShp"
        val channel = fixture.createChannel(prefix, attrs = listOf("普货", "带电"))
        fixture.createFreightTemplate(prefix, channel)

        val shipmentCode = fixture.code("SHP-$prefix")
        val resp = logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("1.2"),
                "logisticsAttributes" to listOf("带电")
            )
        )
        assertThat(resp.status).isEqualTo("CREATED")
        assertThat(resp.trackingNo).startsWith("YTO-")
        assertThat(resp.freight).isEqualByComparingTo("130.00")
    }

    @Test
    fun `shipment rejects unsupported logistics attribute with 6008`() {
        val prefix = "LogShpAttr"
        val channel = fixture.createChannel(prefix, attrs = listOf("普货"))

        assertThatThrownBy {
            logistics.post<ShipmentResponse>(
                "/api/shipment",
                mapOf(
                    "shipmentCode" to fixture.code("SHP-$prefix"),
                    "packageCode" to fixture.code("PKG-$prefix"),
                    "channelCode" to channel,
                    "destinationCountry" to "US",
                    "destinationZone" to "北美",
                    "weight" to BigDecimal("0.5"),
                    "logisticsAttributes" to listOf("危险品")
                )
            )
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6008")
    }

    @Test
    fun `shipment rejects duplicate package with 6007`() {
        val prefix = "LogShpPkg"
        val channel = fixture.createChannel(prefix)
        val pkgCode = "PKG-${fixture.code(prefix)}"
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to fixture.code("SHP-A-$prefix"),
                "packageCode" to pkgCode,
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.4")
            )
        )

        assertThatThrownBy {
            logistics.post<ShipmentResponse>(
                "/api/shipment",
                mapOf(
                    "shipmentCode" to fixture.code("SHP-B-$prefix"),
                    "packageCode" to pkgCode,
                    "channelCode" to channel,
                    "destinationCountry" to "US",
                    "destinationZone" to "北美",
                    "weight" to BigDecimal("0.4")
                )
            )
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6007")
    }

    @Test
    fun `print-label then pick-up drives shipment to PICKED_UP with auto event`() {
        val prefix = "LogShpFlow"
        val channel = fixture.createChannel(prefix)
        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.3")
            )
        )

        val labelled = logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/print-label")
        assertThat(labelled.status).isEqualTo("LABEL_PRINTED")

        val picked = logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/pick-up")
        assertThat(picked.status).isEqualTo("PICKED_UP")
        // pick-up auto-adds an event
        assertThat(picked.events.any { it.statusCode == "PICKED_UP" }).isTrue()
    }

    @Test
    fun `pick-up before label-printed rejected with 6006`() {
        val prefix = "LogShpBad"
        val channel = fixture.createChannel(prefix)
        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.3")
            )
        )

        assertThatThrownBy {
            logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/pick-up")
        }.isInstanceOf(AssertionError::class.java).hasMessageContaining("6006")
    }

    @Test
    fun `adding event with statusCode advances shipment status`() {
        val prefix = "LogShpEvt"
        val channel = fixture.createChannel(prefix)
        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.3")
            )
        )

        logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/print-label")
        logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/pick-up")

        logistics.post<ShipmentEventResponse>(
            "/api/shipment/code/$shipmentCode/event",
            mapOf(
                "location" to "深圳",
                "description" to "已发货",
                "statusCode" to "IN_TRANSIT"
            )
        )
        val after = logistics.get<ShipmentResponse>("/api/shipment/code/$shipmentCode")
        assertThat(after.status).isEqualTo("IN_TRANSIT")

        logistics.post<ShipmentEventResponse>(
            "/api/shipment/code/$shipmentCode/event",
            mapOf(
                "location" to "洛杉矶",
                "description" to "已签收",
                "statusCode" to "DELIVERED"
            )
        )
        val delivered = logistics.get<ShipmentResponse>("/api/shipment/code/$shipmentCode")
        assertThat(delivered.status).isEqualTo("DELIVERED")
        assertThat(delivered.events).hasSize(3) // pick-up auto + IN_TRANSIT + DELIVERED

        // Complete after delivery
        val completed = logistics.put<ShipmentResponse>("/api/shipment/code/$shipmentCode/complete")
        assertThat(completed.status).isEqualTo("COMPLETED")
    }

    @Test
    fun `mark exception works from non-terminal states`() {
        val prefix = "LogShpExc"
        val channel = fixture.createChannel(prefix)
        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to fixture.code("PKG-$prefix"),
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.3")
            )
        )

        val ex = logistics.put<ShipmentResponse>(
            "/api/shipment/code/$shipmentCode/exception",
            mapOf("description" to "清关失败")
        )
        assertThat(ex.status).isEqualTo("EXCEPTION")
    }

    @Test
    fun `query by package returns matching shipment`() {
        val prefix = "LogShpByPkg"
        val channel = fixture.createChannel(prefix)
        val pkgCode = "PKG-${fixture.code(prefix)}"
        val shipmentCode = fixture.code("SHP-$prefix")
        logistics.post<ShipmentResponse>(
            "/api/shipment",
            mapOf(
                "shipmentCode" to shipmentCode,
                "packageCode" to pkgCode,
                "channelCode" to channel,
                "destinationCountry" to "US",
                "destinationZone" to "北美",
                "weight" to BigDecimal("0.3")
            )
        )

        val list = logistics.get<Array<ShipmentResponse>>("/api/shipment/by-package/$pkgCode")
        assertThat(list).hasSize(1)
        assertThat(list[0].shipmentCode).isEqualTo(shipmentCode)
    }
}
