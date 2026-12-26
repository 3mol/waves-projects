package cc.miaooo.waves.ordersync.document

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PlatformProductSynced
import cc.miaooo.waves.common.event.SalesOrderSkuMissing
import cc.miaooo.waves.common.event.SalesOrderSkuMissingPayload
import cc.miaooo.waves.ordersync.cursor.RepositorySyncCursorStore
import cc.miaooo.waves.ordersync.cursor.repository.InMemoryOrderSyncCursorRepository
import cc.miaooo.waves.ordersync.document.dto.BatchReplayRequest
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalProductDocumentRepository
import cc.miaooo.waves.ordersync.document.repository.InMemoryExternalProductSkuIndexRepository
import cc.miaooo.waves.ordersync.spi.ExternalProduct
import cc.miaooo.waves.ordersync.spi.PlatformProductPuller
import cc.miaooo.waves.ordersync.spi.ProductPullBatch
import cc.miaooo.waves.ordersync.spi.RawExternalProduct
import cc.miaooo.waves.ordersync.spi.SyncCursor
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class ProductSyncServiceTest {

    private lateinit var docRepo: InMemoryExternalProductDocumentRepository
    private lateinit var skuIdxRepo: InMemoryExternalProductSkuIndexRepository
    private lateinit var cursorStore: RepositorySyncCursorStore
    private val publishedEvents = mutableListOf<DomainEvent<*, *>>()
    private val eventPublisher = object : EventPublisher {
        override val isTransactional: Boolean = true
        override fun publish(event: DomainEvent<*, *>) {
            publishedEvents.add(event)
        }
    }

    private class MutableClock(var current: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = current
    }

    private class StubProductPuller(
        override var enabled: Boolean = true,
        var batch: ProductPullBatch = ProductPullBatch(emptyList()),
        var onDemandDocs: List<RawExternalProduct> = emptyList(),
        var onDemandCalls: Int = 0,
    ) : PlatformProductPuller {
        override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
        override val shopCode: String = "MEDUSA"
        override val adapterKey: String = "medusa:products:MEDUSA"
        override val mapperVersion: Int = 1
        override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
            this.platform == platform && shopCode.equals("MEDUSA", ignoreCase = true)
        override fun pullProducts(cursor: SyncCursor?, limit: Int): ProductPullBatch = batch
        override fun pullProductsBySkus(skus: Set<String>): List<RawExternalProduct> {
            onDemandCalls++
            return onDemandDocs
        }
        override fun mapDocument(shopCode: String, rawPayloadJson: String): List<ExternalProduct> = when {
            rawPayloadJson.contains("BROKEN") -> throw IllegalStateException("parse error")
            rawPayloadJson.contains("EMPTY") -> emptyList()
            else -> listOf(
                ExternalProduct(
                    shopCode = shopCode,
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    externalProductId = "prod_1",
                    externalVariantId = "var_1",
                    platformSku = "SWEATSHIRT-S",
                    title = "Sweatshirt",
                    status = "published",
                    currencyCode = "USD",
                    listPrice = BigDecimal("29.00"),
                    externalInventoryMetaJson = """{"inventory_item_id":"iitem_1","location_id":"sloc_1"}""",
                ),
            )
        }
    }

    @BeforeEach
    fun setUp() {
        docRepo = InMemoryExternalProductDocumentRepository()
        skuIdxRepo = InMemoryExternalProductSkuIndexRepository()
        cursorStore = RepositorySyncCursorStore(InMemoryOrderSyncCursorRepository())
        publishedEvents.clear()
    }

    @Test
    fun `syncOnce persists raw jsonb sku inventory metadata index and publishes PlatformProductSynced`() {
        val puller = StubProductPuller(
            batch = ProductPullBatch(
                documents = listOf(
                    RawExternalProduct("prod_1", Instant.parse("2026-12-26T05:00:00Z"), """{"id":"prod_1"}""", "published"),
                    RawExternalProduct("prod_empty", null, """{"id":"prod_empty","flag":"EMPTY"}""", "draft"),
                    RawExternalProduct("prod_bad", null, """{"id":"prod_bad","flag":"BROKEN"}""", "draft"),
                ),
                nextCursor = SyncCursor(timestamp = Instant.parse("2026-12-26T05:00:00Z"), lastId = "prod_1"),
            ),
        )
        val clock = MutableClock(Instant.parse("2026-12-26T08:00:00Z"))
        val service = ProductSyncService(docRepo, skuIdxRepo, cursorStore, eventPublisher, listOf(puller), clock)

        val published = service.syncOnce(puller)
        assertThat(published).isEqualTo(1)
        assertThat(publishedEvents.single()).isInstanceOf(PlatformProductSynced::class.java)

        val idx = skuIdxRepo.findByShopCodeAndPlatformSku("MEDUSA", "SWEATSHIRT-S")
        assertThat(idx).isNotNull
        assertThat(idx!!.inventorySyncMeta).contains("iitem_1").contains("sloc_1")
        assertThat(docRepo.findByShopCodeAndExternalProductId("MEDUSA", "prod_empty")?.projectionStatus)
            .isEqualTo(DocumentProjectionStatus.SKIPPED)
        assertThat(docRepo.findByShopCodeAndExternalProductId("MEDUSA", "prod_bad")?.projectionStatus)
            .isEqualTo(DocumentProjectionStatus.FAILED)

        // Replay single & batch
        val d1 = docRepo.findByShopCodeAndExternalProductId("MEDUSA", "prod_1")!!
        val replayed = service.replayById(d1.id!!, forceReplay = true)
        assertThat(replayed.replayCount).isEqualTo(1)
        val batchRes = service.replayBatch(BatchReplayRequest(shopCode = "MEDUSA", forceReplay = true))
        assertThat(batchRes.matched).isEqualTo(3)
        assertThat(batchRes.published).isEqualTo(1)
        assertThat(batchRes.skipped).isEqualTo(1)
        assertThat(batchRes.failed).isEqualTo(1)
        assertThat(service.list("MEDUSA", null, null, null, null, null, PageRequest.of(0, 10)).total).isEqualTo(3)
        assertThat(service.getById(d1.id!!).externalProductId).isEqualTo("prod_1")
    }

    @Test
    fun `on-demand consumer enforces 60s cooldown per shop and sku`() {
        val puller = StubProductPuller(
            onDemandDocs = listOf(RawExternalProduct("prod_1", null, """{"id":"prod_1"}""")),
        )
        val clock = MutableClock(Instant.parse("2026-12-26T08:00:00Z"))
        val service = ProductSyncService(
            docRepo, skuIdxRepo, cursorStore, eventPublisher, listOf(puller), clock, Duration.ofSeconds(60),
        )
        val consumer = SalesOrderSkuMissingConsumer(service)
        val event = SalesOrderSkuMissing(
            aggregateId = "MEDUSA:SO-1",
            payload = SalesOrderSkuMissingPayload("SO-1", "ord_1", SalesPlatform.INDEPENDENT, "MEDUSA", listOf("SWEATSHIRT-S")),
        )

        // First call triggers pull
        consumer.onSkuMissing(event)
        assertThat(puller.onDemandCalls).isEqualTo(1)

        // Within 60s cooldown -> skipped
        clock.current = clock.current.plusSeconds(30)
        consumer.onSkuMissing(event)
        assertThat(puller.onDemandCalls).isEqualTo(1)

        // After 60s cooldown -> allowed again
        clock.current = clock.current.plusSeconds(31)
        consumer.onSkuMissing(event)
        assertThat(puller.onDemandCalls).isEqualTo(2)
    }
}
