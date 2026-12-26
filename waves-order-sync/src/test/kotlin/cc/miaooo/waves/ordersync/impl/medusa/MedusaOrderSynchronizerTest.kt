package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.cursor.entity.OrderSyncCursor
import cc.miaooo.waves.ordersync.cursor.repository.InMemoryOrderSyncCursorRepository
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
class MedusaOrderSynchronizerTest {

    @Mock private lateinit var client: MedusaAdminClient

    private lateinit var props: MedusaSyncProperties
    private lateinit var cursorRepo: InMemoryOrderSyncCursorRepository
    private lateinit var mapper: MedusaOrderMapper
    private lateinit var sync: MedusaOrderSynchronizer

    @BeforeEach
    fun setUp() {
        props = MedusaSyncProperties().apply {
            enabled = true
            apiKey = "sk_test"
            shopCode = "MEDUSA"
            codePrefix = "MEDUSA-"
            intervalMs = 15_000L
            initialDelayMs = 5_000L
            pageSize = 2
            maxPagesPerTick = 2
            lookbackSeconds = 5L
        }
        cursorRepo = InMemoryOrderSyncCursorRepository()
        mapper = MedusaOrderMapper(Clock.fixed(Instant.parse("2026-12-26T04:00:00Z"), ZoneOffset.UTC))
        sync = MedusaOrderSynchronizer(props, client, mapper, cursorRepo)
    }

    private fun dto(id: String, createdAt: String, paymentStatus: String = "captured") = MedusaOrderDto(
        id = id,
        status = "pending",
        paymentStatus = paymentStatus,
        createdAt = createdAt,
        items = listOf(MedusaOrderItemDto(variantSku = "SWEATSHIRT-S", quantity = 1, unitPrice = BigDecimal("10"))),
    )

    @Test
    fun `skips pull when apiKey is blank`() {
        props.apiKey = "  "
        assertThat(sync.platform).isEqualTo(SalesPlatform.INDEPENDENT)
        assertThat(sync.intervalMs).isEqualTo(15_000L)
        assertThat(sync.initialDelayMs).isEqualTo(5_000L)
        assertThat(sync.pull()).isEmpty()
        verifyNoInteractions(client)
    }

    @Test
    fun `paginates up to maxPagesPerTick and commits cursor after publish`() {
        `when`(client.listOrders(null, 2, 0)).thenReturn(
            MedusaOrderListResponse(
                orders = listOf(
                    dto("order_1", "2026-12-26T03:00:00Z"),
                    dto("order_2", "2026-12-26T03:01:00Z"),
                ),
            ),
        )
        `when`(client.listOrders(null, 2, 2)).thenReturn(
            MedusaOrderListResponse(
                orders = listOf(
                    dto("order_2", "2026-12-26T03:01:00Z"), // duplicate across pages
                    dto("order_3", "2026-12-26T03:02:00Z"),
                ),
            ),
        )

        val pulled = sync.pull()
        assertThat(pulled.map { it.platformOrderNo }).containsExactly("order_1", "order_2", "order_3")
        // Cursor not yet persisted until onBatchPublished
        assertThat(cursorRepo.findByAdapterKey("MEDUSA:MEDUSA")).isNull()

        sync.onBatchPublished(pulled)

        val saved = cursorRepo.findByAdapterKey("MEDUSA:MEDUSA")
        assertThat(saved).isNotNull
        assertThat(saved!!.cursorTimestamp).isEqualTo("2026-12-26T03:02:00Z")
        assertThat(saved.lastOrderId).isEqualTo("order_3")
    }

    @Test
    fun `applies lookbackSeconds and deduplicates against lastOrderId and recent cache`() {
        cursorRepo.save(
            OrderSyncCursor().apply {
                adapterKey = "MEDUSA:MEDUSA"
                salesPlatform = SalesPlatform.INDEPENDENT
                shopCode = "MEDUSA"
                cursorTimestamp = "2026-12-26T03:02:00Z"
                lastOrderId = "order_3"
            },
        )
        val expectedSince = Instant.parse("2026-12-26T03:01:55Z")
        `when`(client.listOrders(expectedSince, 2, 0)).thenReturn(
            MedusaOrderListResponse(
                orders = listOf(
                    dto("order_3", "2026-12-26T03:02:00Z"),
                ),
            ),
        )

        val pulled = sync.pull()
        assertThat(pulled).isEmpty()
        verify(client).listOrders(expectedSince, 2, 0)
    }

    @Test
    fun `advances cursor forward and never regresses backward`() {
        cursorRepo.save(
            OrderSyncCursor().apply {
                adapterKey = "MEDUSA:MEDUSA"
                salesPlatform = SalesPlatform.INDEPENDENT
                shopCode = "MEDUSA"
                cursorTimestamp = "2026-12-26T03:10:00Z"
                lastOrderId = "order_latest"
            },
        )
        val expectedSince = Instant.parse("2026-12-26T03:09:55Z")
        `when`(client.listOrders(expectedSince, 2, 0)).thenReturn(
            MedusaOrderListResponse(
                orders = listOf(
                    dto("order_older", "2026-12-26T03:09:58Z"),
                ),
            ),
        )

        val pulled = sync.pull()
        assertThat(pulled.map { it.platformOrderNo }).containsExactly("order_older")
        sync.onBatchPublished(pulled)

        val saved = cursorRepo.findByAdapterKey("MEDUSA:MEDUSA")!!
        assertThat(saved.cursorTimestamp).isEqualTo("2026-12-26T03:10:00Z")
        assertThat(saved.lastOrderId).isEqualTo("order_latest")

        // Second pull skips order_older via recentlyPublishedIds
        assertThat(sync.pull()).isEmpty()
    }

    @Test
    fun `absorbs client exceptions and handles empty responses`() {
        `when`(client.listOrders(null, 2, 0)).thenThrow(RuntimeException("connection refused"))
        assertThat(sync.pull()).isEmpty()

        org.mockito.Mockito.reset(client)
        `when`(client.listOrders(null, 2, 0)).thenReturn(MedusaOrderListResponse(orders = emptyList()))
        assertThat(sync.pull()).isEmpty()

        sync.onBatchPublished(emptyList())
        assertThat(cursorRepo.findByAdapterKey("MEDUSA:MEDUSA")).isNull()
    }
}
