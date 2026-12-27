package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.CursorRecord
import cc.miaooo.waves.ordersync.spi.SyncCursorStore
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

@Tag("order-sync")
@ExtendWith(MockitoExtension::class)
class MedusaOrderSynchronizerTest {

    @Mock private lateinit var client: MedusaAdminClient

    private lateinit var props: MedusaSyncProperties
    private lateinit var cursorStore: FakeSyncCursorStore
    private lateinit var mapper: MedusaOrderMapper
    private lateinit var sync: MedusaOrderSynchronizer

    private class FakeSyncCursorStore : SyncCursorStore {
        private val store = ConcurrentHashMap<String, CursorRecord>()
        override fun findByAdapterKey(adapterKey: String): CursorRecord? = store[adapterKey]
        override fun save(record: CursorRecord): CursorRecord {
            store[record.adapterKey] = record
            return record
        }
    }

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
        cursorStore = FakeSyncCursorStore()
        mapper = MedusaOrderMapper(Clock.fixed(Instant.parse("2026-12-26T04:00:00Z"), ZoneOffset.UTC))
        sync = MedusaOrderSynchronizer(props, client, mapper, cursorStore)
    }

    private fun dto(id: String, createdAt: String, paymentStatus: String = "captured") = MedusaOrderDto(
        id = id,
        status = "pending",
        paymentStatus = paymentStatus,
        createdAt = createdAt,
        items = listOf(MedusaOrderItemDto(variantSku = "SWEATSHIRT-S", quantity = 1, unitPrice = BigDecimal("10"))),
    )

    @Test
    fun `skips pull when apiKey is blank and reflects runtime enabled flag`() {
        props.enabled = false
        assertThat(sync.enabled).isFalse()
        props.enabled = true
        assertThat(sync.enabled).isTrue()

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
                    dto("order_2", "2026-12-26T03:01:00Z"),
                    dto("order_3", "2026-12-26T03:02:00Z"),
                ),
            ),
        )

        val pulled = sync.pull()
        assertThat(pulled.map { it.platformOrderNo }).containsExactly("order_1", "order_2", "order_3")
        assertThat(cursorStore.findByAdapterKey("MEDUSA:MEDUSA")).isNull()

        sync.onBatchPublished(pulled)

        val saved = cursorStore.findByAdapterKey("MEDUSA:MEDUSA")
        assertThat(saved).isNotNull
        assertThat(saved!!.cursorTimestamp).isEqualTo("2026-12-26T03:02:00Z")
        assertThat(saved.lastOrderId).isEqualTo("order_3")
    }

    @Test
    fun `applies lookbackSeconds and deduplicates against lastOrderId and recent cache`() {
        cursorStore.save(
            CursorRecord(
                adapterKey = "MEDUSA:MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                shopCode = "MEDUSA",
                cursorTimestamp = "2026-12-26T03:02:00Z",
                lastOrderId = "order_3",
            ),
        )
        val expectedSince = Instant.parse("2026-12-26T03:01:55Z")
        `when`(client.listOrders(expectedSince, 2, 0)).thenReturn(
            MedusaOrderListResponse(
                orders = listOf(
                    dto("order_3", "2026-12-26T03:02:00Z"),
                ),
            ),
        )

        assertThat(sync.pull()).isEmpty()
        verify(client).listOrders(expectedSince, 2, 0)
    }

    @Test
    fun `advances cursor forward and never regresses backward`() {
        cursorStore.save(
            CursorRecord(
                adapterKey = "MEDUSA:MEDUSA",
                salesPlatform = SalesPlatform.INDEPENDENT,
                shopCode = "MEDUSA",
                cursorTimestamp = "2026-12-26T03:10:00Z",
                lastOrderId = "order_latest",
            ),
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

        val saved = cursorStore.findByAdapterKey("MEDUSA:MEDUSA")!!
        assertThat(saved.cursorTimestamp).isEqualTo("2026-12-26T03:10:00Z")
        assertThat(saved.lastOrderId).isEqualTo("order_latest")

        assertThat(sync.pull()).isEmpty()
    }

    @Test
    fun `absorbs client exceptions and handles empty responses`() {
        `when`(client.listOrders(null, 2, 0)).thenThrow(RuntimeException("connection refused"))
        assertThat(sync.pull()).isEmpty()

        reset(client)
        `when`(client.listOrders(null, 2, 0)).thenReturn(MedusaOrderListResponse(orders = emptyList()))
        assertThat(sync.pull()).isEmpty()

        sync.onBatchPublished(emptyList())
        assertThat(cursorStore.findByAdapterKey("MEDUSA:MEDUSA")).isNull()
    }
}
