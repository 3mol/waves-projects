package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import cc.miaooo.waves.ordersync.spi.PushTrackingCommand
import cc.miaooo.waves.ordersync.spi.TrackedItem
import cc.miaooo.waves.ordersync.spi.TrackingWriteStage
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyMap
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException

@Tag("order-sync")
class MedusaTrackingPusherTest {

    private fun <T> eqArg(value: T): T {
        eq(value)
        return value
    }

    private fun anyBody(): Map<String, Any?> {
        anyMap<String, Any?>()
        return emptyMap()
    }

    private fun props(
        enabled: Boolean = true,
        trackingEnabled: Boolean = true,
        apiKey: String = "sk_test",
        shopCode: String = "MEDUSA",
        locationId: String = "sloc_1",
        trackingUrlTemplate: String = "https://track.example/{channelCode}/{trackingNo}",
    ) = MedusaSyncProperties().apply {
        this.enabled = enabled
        this.trackingPushEnabled = trackingEnabled
        this.apiKey = apiKey
        this.shopCode = shopCode
        this.locationId = locationId
        this.trackingUrlTemplate = trackingUrlTemplate
    }

    private fun cmd(
        existingFulfillmentId: String? = null,
        trackingNo: String = "TRK-001",
        items: List<TrackedItem> = listOf(TrackedItem("SKU-1", 2)),
    ) = PushTrackingCommand(
        salesOrderCode = "MEDUSA-ord_1",
        platformOrderNo = "ord_1",
        shopCode = "MEDUSA",
        salesPlatform = SalesPlatform.INDEPENDENT,
        fulfillmentOrderCode = "FO-1",
        packageCode = "PKG-1",
        shipmentCode = "SHP-1",
        channelCode = "DHL",
        trackingNo = trackingNo,
        existingExternalFulfillmentId = existingFulfillmentId,
        items = items,
    )

    @Test
    fun `supports isolates by platform and shopCode and respects enabled flags`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaTrackingPusher(props(), client)
        assertThat(pusher.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(pusher.adapterName).isEqualTo("MedusaTrackingPusher")
        assertThat(pusher.enabled).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "medusa")).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(pusher.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()
        assertThat(MedusaTrackingPusher(props(trackingEnabled = false), client).enabled).isFalse()
    }

    @Test
    fun `two-step happy path creates fulfillment then shipment with formatted tracking url`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaTrackingPusher(props(), client)

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS))
            .thenReturn(
                """{"order":{"id":"ord_1","status":"pending","items":[{"id":"item_1","variant_sku":"SKU-1","quantity":2}],"fulfillments":[]}}""",
            )
        Mockito.`when`(client.createOrderFulfillment(eqArg("ord_1"), anyBody()))
            .thenReturn("""{"order":{"fulfillments":[{"id":"ful_1","metadata":{"waves_package_code":"PKG-1"}}]}}""")
        Mockito.`when`(client.createOrderShipment(eqArg("ord_1"), eqArg("ful_1"), anyBody()))
            .thenReturn("""{"order":{"fulfillments":[{"id":"ful_1"}]}}""")

        val receipt = pusher.pushTracking(cmd())

        assertThat(receipt.stage).isEqualTo(TrackingWriteStage.SHIPPED)
        assertThat(receipt.externalFulfillmentId).isEqualTo("ful_1")
        assertThat(receipt.externalShipmentId).isEqualTo("ful_1")
        Mockito.verify(client).createOrderFulfillment(eqArg("ord_1"), anyBody())
        Mockito.verify(client).createOrderShipment(eqArg("ord_1"), eqArg("ful_1"), anyBody())
    }

    @Test
    fun `resumes via existingExternalFulfillmentId or metadata without duplicate fulfillment`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaTrackingPusher(props(), client)

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS))
            .thenReturn(
                """{"order":{"id":"ord_1","status":"pending","items":[],"fulfillments":[{"id":"ful_meta","metadata":{"waves_package_code":"PKG-1"},"shipped_at":null,"canceled_at":null,"items":[{"line_item_id":"item_1","quantity":2}],"labels":[]}]}}""",
            )
        Mockito.`when`(client.createOrderShipment(eqArg("ord_1"), eqArg("ful_meta"), anyBody())).thenReturn("{}")

        val receipt = pusher.pushTracking(cmd(existingFulfillmentId = "ful_meta"))
        assertThat(receipt.externalFulfillmentId).isEqualTo("ful_meta")
        assertThat(receipt.stage).isEqualTo(TrackingWriteStage.SHIPPED)
        Mockito.verify(client, Mockito.never()).createOrderFulfillment(eqArg("ord_1"), anyBody())
        Mockito.verify(client).createOrderShipment(eqArg("ord_1"), eqArg("ful_meta"), anyBody())
    }

    @Test
    fun `returns idempotent SHIPPED when tracking number already shipped on matching fulfillment`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaTrackingPusher(props(), client)

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS))
            .thenReturn(
                """{"order":{"id":"ord_1","status":"completed","fulfillments":[{"id":"ful_done","metadata":{"waves_package_code":"PKG-1"},"shipped_at":"2026-12-26T10:00:00Z","canceled_at":null,"labels":[{"tracking_number":"TRK-001"}]}]}}""",
            )

        val receipt = pusher.pushTracking(cmd())
        assertThat(receipt.externalFulfillmentId).isEqualTo("ful_done")
        assertThat(receipt.message).contains("幂等跳过")
        Mockito.verify(client, Mockito.never()).createOrderFulfillment(eqArg("ord_1"), anyBody())
        Mockito.verify(client, Mockito.never()).createOrderShipment(eqArg("ord_1"), eqArg("ful_done"), anyBody())
    }

    @Test
    fun `throws permanent for blank apiKey canceled order missing line items and maps retryable errors`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        assertThatThrownBy { MedusaTrackingPusher(props(apiKey = ""), client).pushTracking(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)

        val pusher = MedusaTrackingPusher(props(), client)
        Mockito.`when`(client.getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS))
            .thenReturn("""{"order":{"id":"ord_1","status":"canceled","items":[],"fulfillments":[]}}""")
        assertThatThrownBy { pusher.pushTracking(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("已取消")

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS))
            .thenReturn("""{"order":{"id":"ord_1","status":"pending","items":[{"id":"i1","variant_sku":"OTHER","quantity":1}],"fulfillments":[]}}""")
        assertThatThrownBy { pusher.pushTracking(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("未匹配到")

        Mockito.doThrow(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "429", HttpHeaders.EMPTY, ByteArray(0), null))
            .`when`(client).getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS)
        assertThatThrownBy { pusher.pushTracking(cmd()) }
            .isInstanceOf(PlatformRetryableException::class.java)

        Mockito.doThrow(HttpServerErrorException.create(HttpStatus.BAD_GATEWAY, "502", HttpHeaders.EMPTY, ByteArray(0), null))
            .`when`(client).getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS)
        assertThatThrownBy { pusher.pushTracking(cmd()) }
            .isInstanceOf(PlatformRetryableException::class.java)

        Mockito.doThrow(ResourceAccessException("timeout"))
            .`when`(client).getOrderRaw("ord_1", MedusaTrackingPusher.ORDER_DETAIL_FIELDS)
        assertThatThrownBy { pusher.pushTracking(cmd()) }
            .isInstanceOf(PlatformRetryableException::class.java)
    }
}
