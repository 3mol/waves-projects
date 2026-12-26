package cc.miaooo.waves.ordersync.writeback

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.HandedOverItemPayload
import cc.miaooo.waves.common.event.SalesOrderCancelled
import cc.miaooo.waves.common.event.SalesOrderCancelledPayload
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.event.SalesPackageHandedOverPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.spi.OrderCancelPushReceipt
import cc.miaooo.waves.ordersync.spi.PlatformOrderCancelPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PlatformRetryableException
import cc.miaooo.waves.ordersync.spi.PlatformTrackingPusher
import cc.miaooo.waves.ordersync.spi.PushOrderCancelCommand
import cc.miaooo.waves.ordersync.spi.PushTrackingCommand
import cc.miaooo.waves.ordersync.spi.TrackingPushReceipt
import cc.miaooo.waves.ordersync.spi.TrackingWriteStage
import cc.miaooo.waves.ordersync.writeback.entity.FulfillmentWritebackRecord
import cc.miaooo.waves.ordersync.writeback.entity.OrderCancelWritebackRecord
import cc.miaooo.waves.ordersync.writeback.repository.InMemoryFulfillmentWritebackRecordRepository
import cc.miaooo.waves.ordersync.writeback.repository.InMemoryOrderCancelWritebackRecordRepository
import cc.miaooo.waves.ordersync.writeback.repository.jpa.JpaFulfillmentWritebackRecordInner
import cc.miaooo.waves.ordersync.writeback.repository.jpa.JpaFulfillmentWritebackRecordRepositoryAdapter
import cc.miaooo.waves.ordersync.writeback.repository.jpa.JpaOrderCancelWritebackRecordInner
import cc.miaooo.waves.ordersync.writeback.repository.jpa.JpaOrderCancelWritebackRecordRepositoryAdapter
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Optional

class WritebackServicesAndControllerTest {

    private val clock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC)
    private val now = LocalDateTime.of(2026, 12, 26, 10, 0)

    private fun trackingEvent(shop: String = "MEDUSA", pkg: String = "PKG-1") = SalesPackageHandedOver(
        aggregateId = "$shop:$pkg",
        payload = SalesPackageHandedOverPayload(
            salesOrderCode = "MEDUSA-ord_1",
            platformOrderNo = "ord_1",
            salesPlatform = SalesPlatform.INDEPENDENT,
            shopCode = shop,
            fulfillmentOrderCode = "FO-1",
            packageCode = pkg,
            shipmentCode = "SHP-1",
            channelCode = "DHL",
            trackingNo = "TRK-1",
            handedOverAt = now,
            items = listOf(HandedOverItemPayload("SKU-1", "INT-1", 2)),
        ),
    )

    private fun cancelEvent(shop: String = "MEDUSA", so: String = "MEDUSA-ord_1") = SalesOrderCancelled(
        aggregateId = "$shop:$so",
        payload = SalesOrderCancelledPayload(
            salesOrderCode = so,
            platformOrderNo = "ord_1",
            salesPlatform = SalesPlatform.INDEPENDENT,
            shopCode = shop,
            reason = "buyer cancel",
            cancelledAt = now,
        ),
    )

    @Test
    fun `TrackingWritebackService handles success idempotency unsupported permanent retryable and manual retry`() {
        val repo = InMemoryFulfillmentWritebackRecordRepository()
        val registry = SimpleMeterRegistry()
        var mode = "SUCCESS"
        val captured = mutableListOf<PushTrackingCommand>()

        val pusher = object : PlatformTrackingPusher {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val adapterName: String = "StubTracking"
            override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
                platform == SalesPlatform.INDEPENDENT && shopCode == "MEDUSA"

            override fun pushTracking(command: PushTrackingCommand): TrackingPushReceipt {
                captured.add(command)
                return when (mode) {
                    "CREATED" -> TrackingPushReceipt(adapterName, "ful_1", null, TrackingWriteStage.FULFILLMENT_CREATED, "created")
                    "PERM" -> throw PlatformPermanentException(adapterName, "LINE_NOT_FOUND", "missing item")
                    "RETRY" -> throw PlatformRetryableException(adapterName, 503, "down")
                    else -> TrackingPushReceipt(adapterName, "ful_1", "ful_1", TrackingWriteStage.SHIPPED, "shipped")
                }
            }
        }
        val service = TrackingWritebackService(repo, listOf(pusher), registry, clock = clock)
        val consumer = SalesPackageHandedOverConsumer(service)

        // 1. Unsupported shop (WAVESSHOP != MEDUSA) -> SKIPPED_UNSUPPORTED
        assertThat(service.handlePackageHandedOver(trackingEvent("WAVESSHOP", "PKG-WS"))).isEqualTo(WritebackStatus.SKIPPED_UNSUPPORTED)

        // 2. Two-step partial stage -> FULFILLMENT_CREATED, then retry transitions to SUCCESS reusing ful_1
        mode = "CREATED"
        consumer.onPackageHandedOver(trackingEvent("MEDUSA", "PKG-PART"))
        assertThat(repo.findByPackageCode("PKG-PART")!!.status).isEqualTo(WritebackStatus.FULFILLMENT_CREATED)
        mode = "SUCCESS"
        val retried = service.retryByPackageCode("PKG-PART")
        assertThat(retried.status).isEqualTo(WritebackStatus.SUCCESS)
        assertThat(retried.retryCount).isEqualTo(1)
        assertThat(captured.last().existingExternalFulfillmentId).isEqualTo("ful_1")
        // Already SUCCESS retry is idempotent no-op
        assertThat(service.retryByPackageCode("PKG-PART").retryCount).isEqualTo(1)
        assertThat(service.handlePackageHandedOver(trackingEvent("MEDUSA", "PKG-PART"))).isEqualTo(WritebackStatus.SUCCESS)

        // 3. Permanent failure records FAILED without throwing; retryable rethrows on Kafka path
        mode = "PERM"
        assertThat(service.handlePackageHandedOver(trackingEvent("MEDUSA", "PKG-PERM"))).isEqualTo(WritebackStatus.FAILED)
        mode = "RETRY"
        assertThatThrownBy { service.handlePackageHandedOver(trackingEvent("MEDUSA", "PKG-RETRY")) }
            .isInstanceOf(PlatformRetryableException::class.java)
        // Manual retry swallows retryable exception and records FAILED
        assertThat(service.retryByPackageCode("PKG-RETRY").status).isEqualTo(WritebackStatus.FAILED)
        assertThatThrownBy { service.retryByPackageCode("NO-SUCH") }.isInstanceOf(BusinessException::class.java)

        assertThat(service.list("MEDUSA", null, null, null, PageRequest.of(0, 20)).total).isEqualTo(3L)
    }

    @Test
    fun `OrderCancelWritebackService handles success idempotency unsupported permanent retryable and manual retry`() {
        val repo = InMemoryOrderCancelWritebackRecordRepository()
        val registry = SimpleMeterRegistry()
        var mode = "SUCCESS"

        val pusher = object : PlatformOrderCancelPusher {
            override val platform: SalesPlatform = SalesPlatform.INDEPENDENT
            override val enabled: Boolean = true
            override val adapterName: String = "StubCancel"
            override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
                platform == SalesPlatform.INDEPENDENT && shopCode == "MEDUSA"

            override fun pushOrderCancel(command: PushOrderCancelCommand): OrderCancelPushReceipt =
                when (mode) {
                    "PERM" -> throw PlatformPermanentException(adapterName, "SHIPPED", "already shipped")
                    "RETRY" -> throw PlatformRetryableException(adapterName, 502, "bad gateway")
                    else -> OrderCancelPushReceipt(adapterName, command.platformOrderNo, alreadyCancelled = false, "ok")
                }
        }
        val service = OrderCancelWritebackService(repo, listOf(pusher), registry, clock = clock)
        val consumer = SalesOrderCancelledConsumer(service)

        assertThat(service.handleOrderCancelled(cancelEvent("WAVESSHOP", "SO-WS"))).isEqualTo(WritebackStatus.SKIPPED_UNSUPPORTED)
        consumer.onOrderCancelled(cancelEvent("MEDUSA", "SO-OK"))
        assertThat(repo.findBySalesOrderCode("SO-OK")!!.status).isEqualTo(WritebackStatus.SUCCESS)
        assertThat(service.handleOrderCancelled(cancelEvent("MEDUSA", "SO-OK"))).isEqualTo(WritebackStatus.SUCCESS)
        assertThat(service.retryBySalesOrderCode("SO-OK").retryCount).isEqualTo(0)

        mode = "PERM"
        assertThat(service.handleOrderCancelled(cancelEvent("MEDUSA", "SO-PERM"))).isEqualTo(WritebackStatus.FAILED)
        mode = "RETRY"
        assertThatThrownBy { service.handleOrderCancelled(cancelEvent("MEDUSA", "SO-RETRY")) }
            .isInstanceOf(PlatformRetryableException::class.java)
        assertThat(service.retryBySalesOrderCode("SO-RETRY").status).isEqualTo(WritebackStatus.FAILED)
        assertThatThrownBy { service.retryBySalesOrderCode("MISSING") }.isInstanceOf(BusinessException::class.java)

        val controller = WritebackController(
            TrackingWritebackService(InMemoryFulfillmentWritebackRecordRepository(), emptyList(), null),
            service,
        )
        assertThat(controller.listFulfillmentWritebacks().code).isEqualTo(200)
        assertThat(controller.listOrderCancels(shopCode = "MEDUSA").data!!.total).isEqualTo(3L)
        mode = "SUCCESS"
        assertThat(controller.retryOrderCancel("SO-RETRY").data!!.status).isEqualTo(WritebackStatus.SUCCESS)
    }

    @Test
    fun `WritebackController delegates fulfillment retry and JPA adapters delegate CRUD and search`() {
        val fRepo = InMemoryFulfillmentWritebackRecordRepository()
        val cRepo = InMemoryOrderCancelWritebackRecordRepository()
        fRepo.save(FulfillmentWritebackRecord().apply { packageCode = "PKG-C"; status = WritebackStatus.FAILED; shopCode = "MEDUSA" })
        val controller = WritebackController(
            TrackingWritebackService(fRepo, emptyList(), null),
            OrderCancelWritebackService(cRepo, emptyList(), null),
        )
        assertThat(controller.retryFulfillmentWriteback("PKG-C").data!!.status).isEqualTo(WritebackStatus.SKIPPED_UNSUPPORTED)

        val pageable = PageRequest.of(0, 10)
        val fInner = Mockito.mock(JpaFulfillmentWritebackRecordInner::class.java)
        val fAdapter = JpaFulfillmentWritebackRecordRepositoryAdapter(fInner)
        val fRec = FulfillmentWritebackRecord().apply { id = 1L; packageCode = "PKG-1"; shopCode = "MEDUSA" }
        Mockito.`when`(fInner.save(fRec)).thenReturn(fRec)
        Mockito.`when`(fInner.findById(1L)).thenReturn(Optional.of(fRec))
        Mockito.`when`(fInner.findAll()).thenReturn(listOf(fRec))
        Mockito.`when`(fInner.findAll(pageable)).thenReturn(PageImpl(listOf(fRec), pageable, 1))
        Mockito.`when`(fInner.existsById(1L)).thenReturn(true)
        Mockito.`when`(fInner.findByPackageCode("PKG-1")).thenReturn(fRec)
        Mockito.`when`(fInner.search("MEDUSA", null, null, null, pageable)).thenReturn(PageImpl(listOf(fRec), pageable, 1))

        assertThat(fAdapter.save(fRec)).isSameAs(fRec)
        assertThat(fAdapter.findById(1L)).isSameAs(fRec)
        assertThat(fAdapter.findAll()).containsExactly(fRec)
        assertThat(fAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(fAdapter.findByPackageCode(" PKG-1 ")).isSameAs(fRec)
        assertThat(fAdapter.search(" medusa ", null, " ", null, pageable).totalElements).isEqualTo(1)
        assertThat(fAdapter.deleteById(1L)).isTrue()

        val cInner = Mockito.mock(JpaOrderCancelWritebackRecordInner::class.java)
        val cAdapter = JpaOrderCancelWritebackRecordRepositoryAdapter(cInner)
        val cRec = OrderCancelWritebackRecord().apply { id = 2L; salesOrderCode = "SO-1"; shopCode = "MEDUSA" }
        Mockito.`when`(cInner.save(cRec)).thenReturn(cRec)
        Mockito.`when`(cInner.findById(2L)).thenReturn(Optional.of(cRec))
        Mockito.`when`(cInner.findAll()).thenReturn(listOf(cRec))
        Mockito.`when`(cInner.findAll(pageable)).thenReturn(PageImpl(listOf(cRec), pageable, 1))
        Mockito.`when`(cInner.existsById(2L)).thenReturn(false)
        Mockito.`when`(cInner.findBySalesOrderCode("SO-1")).thenReturn(cRec)
        Mockito.`when`(cInner.search("MEDUSA", null, null, pageable)).thenReturn(PageImpl(listOf(cRec), pageable, 1))

        assertThat(cAdapter.save(cRec)).isSameAs(cRec)
        assertThat(cAdapter.findById(2L)).isSameAs(cRec)
        assertThat(cAdapter.findAll()).containsExactly(cRec)
        assertThat(cAdapter.findAll(pageable).totalElements).isEqualTo(1)
        assertThat(cAdapter.findBySalesOrderCode(" SO-1 ")).isSameAs(cRec)
        assertThat(cAdapter.search(" medusa ", null, " ", pageable).totalElements).isEqualTo(1)
        assertThat(cAdapter.deleteById(2L)).isFalse()
    }
}
