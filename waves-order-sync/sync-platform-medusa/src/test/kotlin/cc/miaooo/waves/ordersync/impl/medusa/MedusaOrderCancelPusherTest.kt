package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import cc.miaooo.waves.ordersync.spi.PushOrderCancelCommand
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException

@Tag("order-sync")
class MedusaOrderCancelPusherTest {

    private fun props(
        enabled: Boolean = true,
        cancelEnabled: Boolean = true,
        apiKey: String = "sk_test",
        shopCode: String = "MEDUSA",
    ) = MedusaSyncProperties().apply {
        this.enabled = enabled
        this.cancelPushEnabled = cancelEnabled
        this.apiKey = apiKey
        this.shopCode = shopCode
    }

    private fun cmd() = PushOrderCancelCommand(
        salesOrderCode = "MEDUSA-ord_1",
        platformOrderNo = "ord_1",
        shopCode = "MEDUSA",
        salesPlatform = SalesPlatform.INDEPENDENT,
        reason = "buyer request",
    )

    @Test
    fun `supports isolates by platform and shopCode and respects enabled flags`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaOrderCancelPusher(props(), client)
        assertThat(pusher.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(pusher.adapterName).isEqualTo("MedusaOrderCancelPusher")
        assertThat(pusher.enabled).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "medusa")).isTrue()
        assertThat(pusher.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(pusher.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()
        assertThat(MedusaOrderCancelPusher(props(cancelEnabled = false), client).enabled).isFalse()
    }

    @Test
    fun `cancels unshipped order and returns idempotent receipt when already canceled`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        val pusher = MedusaOrderCancelPusher(props(), client)

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaOrderCancelPusher.ORDER_CANCEL_FIELDS))
            .thenReturn("""{"order":{"id":"ord_1","status":"pending","fulfillments":[{"id":"ful_1","shipped_at":null,"canceled_at":null}]}}""")
        Mockito.`when`(client.cancelOrder("ord_1")).thenReturn("{}")

        val receipt = pusher.pushOrderCancel(cmd())
        assertThat(receipt.alreadyCancelled).isFalse()
        assertThat(receipt.externalOrderId).isEqualTo("ord_1")
        Mockito.verify(client).cancelOrder("ord_1")

        Mockito.`when`(client.getOrderRaw("ord_1", MedusaOrderCancelPusher.ORDER_CANCEL_FIELDS))
            .thenReturn("""{"order":{"id":"ord_1","status":"canceled","fulfillments":[]}}""")
        val idem = pusher.pushOrderCancel(cmd())
        assertThat(idem.alreadyCancelled).isTrue()
    }

    @Test
    fun `blocks cancel when active shipped fulfillment exists and classifies HTTP errors`() {
        val client = Mockito.mock(MedusaAdminClient::class.java)
        assertThatThrownBy { MedusaOrderCancelPusher(props(apiKey = " "), client).pushOrderCancel(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)

        val pusher = MedusaOrderCancelPusher(props(), client)
        Mockito.`when`(client.getOrderRaw("ord_1", MedusaOrderCancelPusher.ORDER_CANCEL_FIELDS))
            .thenReturn("""{"order":{"id":"ord_1","status":"pending","fulfillments":[{"id":"ful_1","shipped_at":"2026-12-26T09:00:00Z","canceled_at":null}]}}""")
        assertThatThrownBy { pusher.pushOrderCancel(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)
            .hasMessageContaining("已发货")

        Mockito.doThrow(HttpClientErrorException.create(HttpStatus.NOT_FOUND, "404", HttpHeaders.EMPTY, ByteArray(0), null))
            .`when`(client).getOrderRaw("ord_1", MedusaOrderCancelPusher.ORDER_CANCEL_FIELDS)
        assertThatThrownBy { pusher.pushOrderCancel(cmd()) }
            .isInstanceOf(PlatformPermanentException::class.java)

        Mockito.doThrow(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "500", HttpHeaders.EMPTY, ByteArray(0), null))
            .`when`(client).getOrderRaw("ord_1", MedusaOrderCancelPusher.ORDER_CANCEL_FIELDS)
        assertThatThrownBy { pusher.pushOrderCancel(cmd()) }
            .isInstanceOf(PlatformRetryableException::class.java)
    }
}
