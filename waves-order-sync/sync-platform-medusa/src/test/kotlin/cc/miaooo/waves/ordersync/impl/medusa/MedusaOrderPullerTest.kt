package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.OrderMapResult
import cc.miaooo.waves.ordersync.spi.SyncCursor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class MedusaOrderPullerTest {

    @Mock private lateinit var client: MedusaAdminClient

    private lateinit var props: MedusaSyncProperties
    private lateinit var puller: MedusaOrderPuller

    @BeforeEach
    fun setUp() {
        props = MedusaSyncProperties().apply {
            enabled = true
            apiKey = "sk_test"
            shopCode = "MEDUSA"
            codePrefix = "MEDUSA-"
            pageSize = 2
            maxPagesPerTick = 2
            lookbackSeconds = 5L
        }
        val mapper = MedusaOrderMapper(Clock.fixed(Instant.parse("2026-12-26T04:00:00Z"), ZoneOffset.UTC))
        puller = MedusaOrderPuller(props, client, mapper)
    }

    private fun orderJson(
        id: String,
        createdAt: String = "2026-12-26T03:00:00Z",
        status: String = "pending",
        paymentStatus: String = "captured",
        sku: String = "SWEATSHIRT-S",
    ) = """
        {
          "id": "$id",
          "display_id": 1,
          "status": "$status",
          "payment_status": "$paymentStatus",
          "currency_code": "eur",
          "created_at": "$createdAt",
          "updated_at": "$createdAt",
          "items": [
            {"id": "line_1", "variant_sku": "$sku", "quantity": 2, "unit_price": 19.5}
          ]
        }
    """.trimIndent()

    @Test
    fun `supports matches only INDEPENDENT and configured shopCode`() {
        assertThat(puller.supports(SalesPlatform.INDEPENDENT, "MEDUSA")).isTrue()
        assertThat(puller.supports(SalesPlatform.INDEPENDENT, "WAVESSHOP")).isFalse()
        assertThat(puller.supports(SalesPlatform.AMAZON, "MEDUSA")).isFalse()
    }

    @Test
    fun `pullOrders paginates deduplicates advances cursor and skips when apiKey blank`() {
        props.apiKey = ""
        assertThat(puller.pullOrders(null, 2).documents).isEmpty()
        verifyNoInteractions(client)

        props.apiKey = "sk_test"
        `when`(client.listOrdersRaw(null, 2, 0)).thenReturn(
            listOf(
                orderJson("order_1", "2026-12-26T03:00:00Z"),
                orderJson("order_2", "2026-12-26T03:01:00Z"),
            ),
        )
        `when`(client.listOrdersRaw(null, 2, 2)).thenReturn(
            listOf(
                orderJson("order_2", "2026-12-26T03:01:00Z"),
                orderJson("order_3", "2026-12-26T03:02:00Z"),
            ),
        )

        val batch = puller.pullOrders(null, 2)
        assertThat(batch.documents.map { it.externalOrderId }).containsExactly("order_1", "order_2", "order_3")
        assertThat(batch.nextCursor?.timestamp).isEqualTo(Instant.parse("2026-12-26T03:02:00Z"))
        assertThat(batch.nextCursor?.lastId).isEqualTo("order_3")
    }

    @Test
    fun `pullOrders applies lookback and swallows client failure`() {
        val cursor = SyncCursor(timestamp = Instant.parse("2026-12-26T03:02:00Z"), lastId = "order_2")
        val since = Instant.parse("2026-12-26T03:01:55Z")
        `when`(client.listOrdersRaw(since, 2, 0)).thenThrow(RuntimeException("connection refused"))
        assertThat(puller.pullOrders(cursor, 2).documents).isEmpty()
        verify(client).listOrdersRaw(since, 2, 0)
    }

    @Test
    fun `mapDocument maps valid order and skips canceled unpaid or sku-less orders`() {
        val mapped = puller.mapDocument("medusa", orderJson("order_10"))
        assertThat(mapped).isInstanceOf(OrderMapResult.Mapped::class.java)
        val order = (mapped as OrderMapResult.Mapped).order
        assertThat(order.salesOrderCode).isEqualTo("MEDUSA-order_10")
        assertThat(order.shopCode).isEqualTo("MEDUSA")
        assertThat(order.currencyCode).isEqualTo("EUR")
        assertThat(order.items.single().externalLineItemId).isEqualTo("line_1")
        assertThat(order.items.single().unitPrice).isEqualByComparingTo(BigDecimal("19.50"))

        assertThat(puller.mapDocument("MEDUSA", orderJson("ord_cancel", status = "canceled")))
            .isInstanceOf(OrderMapResult.Skipped::class.java)
        assertThat(puller.mapDocument("MEDUSA", orderJson("ord_unpaid", paymentStatus = "awaiting")))
            .isInstanceOf(OrderMapResult.Skipped::class.java)
        assertThat(puller.mapDocument("MEDUSA", orderJson("ord_nosku", sku = "")))
            .isInstanceOf(OrderMapResult.Skipped::class.java)
        assertThat(puller.mapDocument("MEDUSA", orderJson("")))
            .isInstanceOf(OrderMapResult.Skipped::class.java)
    }
}
