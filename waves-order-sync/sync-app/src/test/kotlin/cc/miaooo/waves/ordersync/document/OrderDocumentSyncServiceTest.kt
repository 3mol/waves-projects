package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformOrderReceived
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.cursor.RepositorySyncCursorStore
import cc.miaooo.waves.ordersync.cursor.repository.InMemoryOrderSyncCursorRepository
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalOrderDocumentRepository
import cc.miaooo.waves.ordersync.spi.ExternalOrder
import cc.miaooo.waves.ordersync.spi.ExternalOrderItem
import cc.miaooo.waves.ordersync.spi.OrderMapResult
import cc.miaooo.waves.ordersync.spi.OrderPullBatch
import cc.miaooo.waves.ordersync.spi.PlatformOrderPuller
import cc.miaooo.waves.ordersync.spi.RawExternalOrder
import cc.miaooo.waves.ordersync.spi.SyncCursor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class OrderDocumentSyncServiceTest {

    private lateinit var docRepo: InMemoryExternalOrderDocumentRepository
    private lateinit var cursorStore: RepositorySyncCursorStore
    private val publishedEvents = mutableListOf<DomainEvent<*, *>>()
    private val eventPublisher = object : EventPublisher {
        override val isTransactional: Boolean = true
        override fun publish(event: DomainEvent<*, *>) {
            publishedEvents.add(event)
        }
    }
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-26T08:00:00Z"), ZoneOffset.UTC)

    private class StubOrderPuller(
        override var enabled: Boolean = true,
        var batch: OrderPullBatch = OrderPullBatch(emptyList()),
        var mapper: (String, String) -> OrderMapResult = { shop, raw ->
            when {
                raw.contains("BROKEN") -> throw IllegalArgumentException("bad json")
                raw.contains("CANCEL") -> OrderMapResult.Skipped("canceled")
                else -> OrderMapResult.Mapped(
                    ExternalOrder(
                        salesOrderCode = "MEDUSA-ord_1",
                        platformOrderNo = "ord_1",
                        salesPlatform = SalesPlatform.INDEPENDENT,
                        shopCode = shop,
                        items = listOf(ExternalOrderItem("SKU-1", 1, BigDecimal("19.99"))),
                        placedAt = LocalDateTime.of(2026, 12, 26, 8, 0),
                    ),
                )
            }
        },
    ) : PlatformOrderPuller {
        override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
        override val shopCode: String = "MEDUSA"
        override val adapterKey: String = "medusa:orders:MEDUSA"
        override val mapperVersion: Int = 2
        override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
            this.platform == platform && shopCode.equals("MEDUSA", ignoreCase = true)
        override fun pullOrders(cursor: SyncCursor?, limit: Int): OrderPullBatch = batch
        override fun mapDocument(shopCode: String, rawPayloadJson: String): OrderMapResult = mapper(shopCode, rawPayloadJson)
    }

    @BeforeEach
    fun setUp() {
        docRepo = InMemoryExternalOrderDocumentRepository()
        cursorStore = RepositorySyncCursorStore(InMemoryOrderSyncCursorRepository())
        publishedEvents.clear()
    }

    @Test
    fun `syncOnce stores raw jsonb isolates mapping failures deduplicates unchanged hash and advances cursor`() {
        val puller = StubOrderPuller(
            batch = OrderPullBatch(
                documents = listOf(
                    RawExternalOrder("ord_1", Instant.parse("2026-12-26T07:00:00Z"), null, """{"id":"ord_1","extra":1}""", "pending", "captured"),
                    RawExternalOrder("ord_2", Instant.parse("2026-12-26T07:01:00Z"), null, """{"id":"ord_2","flag":"CANCEL"}""", "canceled", "captured"),
                    RawExternalOrder("ord_3", Instant.parse("2026-12-26T07:02:00Z"), null, """{"id":"ord_3","flag":"BROKEN"}""", "pending", "captured"),
                ),
                nextCursor = SyncCursor(timestamp = Instant.parse("2026-12-26T07:02:00Z"), lastId = "ord_3"),
            ),
        )
        val service = OrderDocumentSyncService(docRepo, cursorStore, eventPublisher, listOf(puller), fixedClock)

        val count = service.syncOnce(puller)
        assertThat(count).isEqualTo(1)
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.single()).isInstanceOf(PlatformOrderReceived::class.java)

        val d1 = docRepo.findByShopCodeAndExternalOrderId("MEDUSA", "ord_1")!!
        val d2 = docRepo.findByShopCodeAndExternalOrderId("MEDUSA", "ord_2")!!
        val d3 = docRepo.findByShopCodeAndExternalOrderId("MEDUSA", "ord_3")!!
        assertThat(d1.projectionStatus).isEqualTo(DocumentProjectionStatus.PUBLISHED)
        assertThat(d1.rawPayload).contains("extra")
        assertThat(d2.projectionStatus).isEqualTo(DocumentProjectionStatus.SKIPPED)
        assertThat(d3.projectionStatus).isEqualTo(DocumentProjectionStatus.FAILED)
        assertThat(d3.lastError).contains("bad json")
        assertThat(cursorStore.findByAdapterKey("medusa:orders:MEDUSA")?.lastOrderId).isEqualTo("ord_3")

        // Second sync with unchanged hash skips re-publishing ord_1
        publishedEvents.clear()
        val second = service.syncOnce(puller)
        assertThat(second).isEqualTo(0)
        assertThat(publishedEvents).isEmpty()

        // Empty batch returns 0
        puller.batch = OrderPullBatch(emptyList())
        assertThat(service.syncOnce(puller)).isEqualTo(0)
    }

    @Test
    fun `replayById and replayBatch work even when puller disabled and respect forceReplay`() {
        val puller = StubOrderPuller(
            enabled = false,
            batch = OrderPullBatch(
                documents = listOf(
                    RawExternalOrder("ord_1", null, null, """{"id":"ord_1"}"""),
                    RawExternalOrder("ord_3", null, null, """{"id":"ord_3","flag":"BROKEN"}"""),
                ),
            ),
        )
        val service = OrderDocumentSyncService(docRepo, cursorStore, eventPublisher, listOf(puller), fixedClock)
        service.syncOnce(puller)
        val d1 = docRepo.findByShopCodeAndExternalOrderId("MEDUSA", "ord_1")!!
        val d3 = docRepo.findByShopCodeAndExternalOrderId("MEDUSA", "ord_3")!!

        // forceReplay=false keeps already PUBLISHED untouched
        publishedEvents.clear()
        val noOp = service.replayById(d1.id!!, forceReplay = false)
        assertThat(noOp.replayCount).isEqualTo(0)
        assertThat(publishedEvents).isEmpty()

        // Fix mapper and replay d3
        puller.mapper = { shop, _ ->
            OrderMapResult.Mapped(
                ExternalOrder(
                    salesOrderCode = "MEDUSA-ord_3",
                    platformOrderNo = "ord_3",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    shopCode = shop,
                    items = listOf(ExternalOrderItem("SKU-3", 1, BigDecimal.ONE)),
                    placedAt = LocalDateTime.of(2026, 12, 26, 8, 0),
                ),
            )
        }
        val replayed = service.replayById(d3.id!!, forceReplay = true)
        assertThat(replayed.projectionStatus).isEqualTo(DocumentProjectionStatus.PUBLISHED)
        assertThat(replayed.replayCount).isEqualTo(1)
        assertThat(replayed.lastReplayedAt).isNotNull()
        assertThat(publishedEvents).hasSize(1)

        // Batch replay
        val batchRes = service.replayBatch(BatchReplayRequest(shopCode = "MEDUSA", forceReplay = true))
        assertThat(batchRes.matched).isEqualTo(2)
        assertThat(batchRes.published).isEqualTo(2)
        assertThat(batchRes.failed).isEqualTo(0)

        assertThat(service.list("MEDUSA", SalesPlatform.INDEPENDENT, null, null, null, null, PageRequest.of(0, 10)).total).isEqualTo(2)
        assertThat(service.getById(d1.id!!).externalOrderId).isEqualTo("ord_1")
        assertThatThrownBy { service.getById(999L) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { service.replayById(999L) }.isInstanceOf(BusinessException::class.java)
    }
}
