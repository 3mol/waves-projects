package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.dto.DeliverBoxRequest
import cc.miaooo.waves.logistics.dto.FreightResponse
import cc.miaooo.waves.logistics.dto.MultiPackageShipmentBoxRequest
import cc.miaooo.waves.logistics.entity.LogisticsChannel
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import cc.miaooo.waves.logistics.repository.InMemoryMultiPackageShipmentRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentCaptor
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.any
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.domain.PageRequest
import java.math.BigDecimal

@Tag("logistics")
@ExtendWith(MockitoExtension::class)
class MultiPackageShipmentServiceTest {

    @Mock private lateinit var logisticsChannelService: LogisticsChannelService
    @Mock private lateinit var freightCalculationService: FreightCalculationService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var repository: InMemoryMultiPackageShipmentRepository
    private lateinit var service: MultiPackageShipmentService

    @BeforeEach
    fun setUp() {
        repository = InMemoryMultiPackageShipmentRepository()
        service = MultiPackageShipmentService(
            repository,
            logisticsChannelService,
            freightCalculationService,
            eventPublisher,
        )
    }

    private fun saveMps(code: String, status: ShipmentStatus): MultiPackageShipment {
        return repository.save(
            MultiPackageShipment().apply {
                shipmentCode = code
                channelCode = "CH-1"
                trackingNo = "MPS-TRK-$code"
                destinationWarehouseCode = "WH-US"
                this.status = status
            }
        )
    }

    private fun stubChannel(
        code: String = "CH-1",
        enabled: Boolean = true,
        supportedAttributes: List<String> = emptyList(),
    ): LogisticsChannel = LogisticsChannel().apply {
        this.code = code
        this.name = "渠道"
        this.carrier = "SF"
        this.enabled = enabled
        this.supportedLogisticsAttributes = supportedAttributes.toMutableList()
    }.also { `when`(logisticsChannelService.findByCode(code)).thenReturn(it) }

    private fun boxRequest(
        boxCode: String,
        transferOrderCode: String = "TO-1",
        skuCode: String = "SKU-1",
        quantity: Int = 2,
    ) = MultiPackageShipmentBoxRequest(
        boxCode = boxCode,
        transferOrderCode = transferOrderCode,
        items = listOf(SkuQty(skuCode = skuCode, quantity = quantity)),
    )

    private fun createRequest(
        code: String = "MPS-NEW",
        boxes: List<MultiPackageShipmentBoxRequest> = listOf(boxRequest("BOX-1"), boxRequest("BOX-2")),
        zone: String = "",
        weight: BigDecimal? = null,
        attributes: List<String> = emptyList(),
    ) = CreateMultiPackageShipmentRequest(
        shipmentCode = code,
        boxes = boxes,
        destinationWarehouseCode = "WH-US",
        channelCode = "CH-1",
        destinationZone = zone,
        weight = weight,
        logisticsAttributes = attributes,
    )

    private fun anyEvent(): DomainEvent<*, *> =
        any(ShipmentCompleted::class.java) ?: dummyCompletedEvent()

    private fun dummyCompletedEvent(): DomainEvent<*, *> = ShipmentCompleted(
        "stub",
        ShipmentCompletedPayload(
            shipmentCode = "stub",
            destinationWarehouseCode = "stub",
            boxes = listOf(
                ShipmentBoxPayload(
                    boxCode = "stub",
                    transferOrderCode = "stub",
                    items = listOf(TransferItemSnapshot(skuCode = "stub", quantity = 1)),
                )
            ),
        )
    )

    @Test
    fun `stats counts multi-package shipments by status and list supports multi-status filtering`() {
        saveMps("MPS-1", ShipmentStatus.CREATED)
        saveMps("MPS-2", ShipmentStatus.IN_TRANSIT)
        saveMps("MPS-3", ShipmentStatus.COMPLETED)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(3)
        assertThat(stats.byStatus[ShipmentStatus.CREATED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.IN_TRANSIT.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.COMPLETED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.EXCEPTION.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(ShipmentStatus.CREATED, ShipmentStatus.COMPLETED),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.shipmentCode })
            .containsExactlyInAnyOrder("MPS-1", "MPS-3")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(3)
    }

    // —— create 校验分支 ——

    @Test
    @DisplayName("create：货件编码重复时被拒绝 6005")
    fun shouldRejectDuplicateCodeOnCreate() {
        saveMps("MPS-1", ShipmentStatus.CREATED)

        val e = assertThrows<BusinessException> { service.create(createRequest(code = "MPS-1")) }
        assertEquals(BusinessException.SHIPMENT_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：渠道不存在时被拒绝 6001")
    fun shouldRejectUnknownChannelOnCreate() {
        `when`(logisticsChannelService.findByCode("CH-NOPE")).thenReturn(null)

        val e = assertThrows<BusinessException> {
            service.create(createRequest().copy(channelCode = "CH-NOPE"))
        }
        assertEquals(BusinessException.CHANNEL_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("create：渠道已停用时被拒绝 6003")
    fun shouldRejectDisabledChannelOnCreate() {
        stubChannel(enabled = false)

        val e = assertThrows<BusinessException> { service.create(createRequest()) }
        assertEquals(BusinessException.CHANNEL_DISABLED, e.code)
    }

    @Test
    @DisplayName("create：物流属性不被渠道支持时被拒绝 6008")
    fun shouldRejectUnsupportedAttributeOnCreate() {
        stubChannel(supportedAttributes = listOf("BATTERY"))

        val e = assertThrows<BusinessException> {
            service.create(createRequest(attributes = listOf("LIQUID")))
        }
        assertEquals(BusinessException.LOGISTICS_ATTR_NOT_SUPPORTED, e.code)
    }

    @Test
    @DisplayName("create：请求内箱号重复时被拒绝 5019")
    fun shouldRejectDuplicateBoxCodeInRequest() {
        stubChannel()

        val e = assertThrows<BusinessException> {
            service.create(
                createRequest(boxes = listOf(boxRequest("BOX-1"), boxRequest("BOX-1", transferOrderCode = "TO-2")))
            )
        }
        assertEquals(BusinessException.BOX_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：箱号已被其他货件占用时被拒绝 5019")
    fun shouldRejectGloballyOccupiedBoxCode() {
        stubChannel()
        service.create(createRequest(code = "MPS-1", boxes = listOf(boxRequest("BOX-USED"))))

        val e = assertThrows<BusinessException> {
            service.create(createRequest(code = "MPS-2", boxes = listOf(boxRequest("BOX-USED"))))
        }
        assertEquals(BusinessException.BOX_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：成功初始化全部箱子为已创建状态并快照明细")
    fun shouldCreateWithBoxesInitialized() {
        stubChannel()

        val response = service.create(
            createRequest(
                boxes = listOf(
                    boxRequest("BOX-1", transferOrderCode = "TO-1", skuCode = "SKU-A", quantity = 3),
                    boxRequest("BOX-2", transferOrderCode = "TO-2", skuCode = "SKU-B", quantity = 1),
                )
            )
        )

        assertThat(response.status).isEqualTo(ShipmentStatus.CREATED)
        assertThat(response.trackingNo).startsWith("SF-MPS-")
        assertThat(response.boxes).hasSize(2)
        assertThat(response.boxes.map { it.status }).containsOnly(BoxStatus.CREATED)
        val box1 = response.boxes.first { it.boxCode == "BOX-1" }
        assertThat(box1.transferOrderCode).isEqualTo("TO-1")
        assertThat(box1.items).hasSize(1)
        assertThat(box1.items.single().skuCode).isEqualTo("SKU-A")
        assertThat(box1.items.single().quantity).isEqualTo(3)
    }

    @Test
    @DisplayName("create：提供分区与重量时自动计算运费，模板缺失时静默降级")
    fun shouldAutoCalcFreightAndSwallowFailureOnCreate() {
        stubChannel()
        `when`(
            freightCalculationService.calculate(
                any(CalculateFreightRequest::class.java)
                    ?: CalculateFreightRequest("CH-1", "ZONE-A", BigDecimal.ONE)
            )
        )
            .thenReturn(
                FreightResponse("CH-1", "ZONE-A", BigDecimal("5"), BigDecimal("20.00"), "FT-1")
            )
            .thenThrow(BusinessException(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, "无模板"))

        val withFreight = service.create(createRequest(zone = "ZONE-A", weight = BigDecimal("5")))
        assertThat(withFreight.freight).isEqualByComparingTo(BigDecimal("20.00"))

        // 无模板时货件仍创建成功，运费留空（与 ShipmentService 同语义）；换箱号避免全局占用校验
        val withoutFreight = service.create(
            createRequest(
                code = "MPS-2",
                boxes = listOf(boxRequest("BOX-3")),
                zone = "ZONE-A",
                weight = BigDecimal("5"),
            )
        )
        assertThat(withoutFreight.status).isEqualTo(ShipmentStatus.CREATED)
        assertThat(withoutFreight.freight).isNull()
    }

    // —— dispatch / deliverBox 状态机 ——

    @Test
    @DisplayName("dispatch：发运成功并把全部箱子置为已发运")
    fun shouldDispatchAllBoxes() {
        stubChannel()
        service.create(createRequest())

        val response = service.dispatch("MPS-NEW")

        assertThat(response.status).isEqualTo(ShipmentStatus.IN_TRANSIT)
        assertThat(response.dispatchedAt).isNotNull
        assertThat(response.boxes.map { it.status }).containsOnly(BoxStatus.DISPATCHED)
        assertThat(response.boxes.map { it.dispatchedAt }).allMatch { it != null }
    }

    @Test
    @DisplayName("dispatch：非创建状态发运被拒绝 6006")
    fun shouldRejectDispatchOnInvalidStatus() {
        saveMps("MPS-1", ShipmentStatus.IN_TRANSIT)

        val e = assertThrows<BusinessException> { service.dispatch("MPS-1") }
        assertEquals(BusinessException.SHIPMENT_STATUS_INVALID, e.code)
    }

    @Test
    @DisplayName("deliverBox：非运输中状态交付被拒绝 6006")
    fun shouldRejectDeliverBoxWhenNotInTransit() {
        stubChannel()
        service.create(createRequest())
        // CREATED 状态直接交付箱被拒
        val e = assertThrows<BusinessException> { service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-1")) }
        assertEquals(BusinessException.SHIPMENT_STATUS_INVALID, e.code)
    }

    @Test
    @DisplayName("deliverBox：箱号不在货件内被拒绝 5018")
    fun shouldRejectUnknownBoxOnDeliverBox() {
        stubChannel()
        service.create(createRequest())
        service.dispatch("MPS-NEW")

        val e = assertThrows<BusinessException> {
            service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-NOPE"))
        }
        assertEquals(BusinessException.BOX_NOT_FOUND, e.code)
    }

    @Test
    @DisplayName("deliverBox：重复交付同一箱被拒绝 6006")
    fun shouldRejectDeliverBoxTwice() {
        stubChannel()
        service.create(createRequest())
        service.dispatch("MPS-NEW")
        service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-1"))

        val e = assertThrows<BusinessException> {
            service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-1"))
        }
        assertEquals(BusinessException.SHIPMENT_STATUS_INVALID, e.code)
    }

    @Test
    @DisplayName("deliverBox：部分交付不发布事件，全部交付后货件完成并发布事件")
    fun shouldCompleteAndPublishWhenAllBoxesDelivered() {
        stubChannel()
        `when`(eventPublisher.isTransactional).thenReturn(true)
        service.create(createRequest())
        service.dispatch("MPS-NEW")

        // 首箱交付：货件仍 IN_TRANSIT，不发布完成事件
        val partial = service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-1"))
        assertThat(partial.status).isEqualTo(ShipmentStatus.IN_TRANSIT)
        verify(eventPublisher, never()).publish(anyEvent())

        val completed = service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-2"))
        assertThat(completed.status).isEqualTo(ShipmentStatus.COMPLETED)
        assertThat(completed.completedAt).isNotNull
        verify(eventPublisher, times(1)).publish(anyEvent())
    }

    @Test
    @DisplayName("deliverBox：有运费时同时发布带运费完成事件与调拨头程运费结算事件（含币种区分）")
    fun shouldPublishFreightOnCompletedAndTransferFreightSettlement() {
        stubChannel()
        `when`(eventPublisher.isTransactional).thenReturn(true)
        `when`(
            freightCalculationService.calculate(
                any(CalculateFreightRequest::class.java)
                    ?: CalculateFreightRequest("CH-1", "ZONE-A", BigDecimal.ONE)
            )
        ).thenReturn(FreightResponse("CH-1", "ZONE-A", BigDecimal("5"), BigDecimal("120.00"), "FT-1"))

        val created = service.create(
            createRequest(
                code = "MPS-FRT-CNY",
                boxes = listOf(boxRequest("BOX-FRT-1")),
                zone = "ZONE-A",
                weight = BigDecimal("5"),
            ).copy(currencyCode = "  ")
        )
        assertThat(created.currencyCode).isEqualTo("CNY")
        service.dispatch("MPS-FRT-CNY")
        service.deliverBox("MPS-FRT-CNY", DeliverBoxRequest("BOX-FRT-1"))

        val captor = ArgumentCaptor.forClass(DomainEvent::class.java)
        verify(eventPublisher, times(2)).publish(captor.capture() ?: dummyCompletedEvent())
        val completed = captor.allValues.filterIsInstance<ShipmentCompleted>().single()
        assertThat(completed.payload.freight).isEqualByComparingTo(BigDecimal("120.00"))
        assertThat(completed.payload.freightCurrency).isEqualTo("CNY")
        assertThat(completed.payload.freightExchangeRate).isEqualByComparingTo(BigDecimal.ONE)

        val settlement = captor.allValues.filterIsInstance<ShipmentFreightSettlementRequested>().single()
        assertThat(settlement.payload.itemCode).isEqualTo("SI-MPS-MPS-FRT-CNY")
        assertThat(settlement.payload.sourceType).isEqualTo(SettlementSourceType.TRANSFER_FREIGHT)
        assertThat(settlement.payload.currencyCode).isEqualTo("CNY")
        assertThat(settlement.payload.amount).isEqualByComparingTo(BigDecimal("120.00"))
        assertThat(settlement.payload.amountBase).isEqualByComparingTo(BigDecimal("120.00"))
    }

    @Test
    @DisplayName("deliverBox：外币货件完成时 freightExchangeRate 与 amountBase 留空待下游解析")
    fun shouldLeaveExchangeRateNullForForeignCurrencyMps() {
        stubChannel()
        `when`(eventPublisher.isTransactional).thenReturn(true)
        `when`(
            freightCalculationService.calculate(
                any(CalculateFreightRequest::class.java)
                    ?: CalculateFreightRequest("CH-1", "ZONE-A", BigDecimal.ONE)
            )
        ).thenReturn(FreightResponse("CH-1", "ZONE-A", BigDecimal("5"), BigDecimal("30.00"), "FT-1"))

        val created = service.create(
            createRequest(
                code = "MPS-FRT-USD",
                boxes = listOf(boxRequest("BOX-FRT-2")),
                zone = "ZONE-A",
                weight = BigDecimal("5"),
            ).copy(currencyCode = "usd")
        )
        assertThat(created.currencyCode).isEqualTo("USD")
        service.dispatch("MPS-FRT-USD")
        service.deliverBox("MPS-FRT-USD", DeliverBoxRequest("BOX-FRT-2"))

        val captor = ArgumentCaptor.forClass(DomainEvent::class.java)
        verify(eventPublisher, times(2)).publish(captor.capture() ?: dummyCompletedEvent())
        val completed = captor.allValues.filterIsInstance<ShipmentCompleted>().single()
        assertThat(completed.payload.freightCurrency).isEqualTo("USD")
        assertThat(completed.payload.freightExchangeRate).isNull()
        val settlement = captor.allValues.filterIsInstance<ShipmentFreightSettlementRequested>().single()
        assertThat(settlement.payload.currencyCode).isEqualTo("USD")
        assertThat(settlement.payload.amountBase).isNull()
    }

    @Test
    @DisplayName("deliverBox：非事务发布器抛异常被吞掉，货件仍完成")
    fun shouldSwallowPublishFailureOnComplete() {
        stubChannel()
        `when`(eventPublisher.isTransactional).thenReturn(false)
        `when`(eventPublisher.publish(anyEvent())).thenThrow(RuntimeException("kafka down"))
        service.create(createRequest(boxes = listOf(boxRequest("BOX-1"))))
        service.dispatch("MPS-NEW")

        val response = service.deliverBox("MPS-NEW", DeliverBoxRequest("BOX-1"))

        assertThat(response.status).isEqualTo(ShipmentStatus.COMPLETED)
    }

    @Test
    @DisplayName("getByCode：货件不存在时被拒绝 6004")
    fun shouldRejectUnknownCodeOnGet() {
        val e = assertThrows<BusinessException> { service.getByCode("MPS-NOPE") }
        assertEquals(BusinessException.SHIPMENT_NOT_FOUND, e.code)
    }
}
