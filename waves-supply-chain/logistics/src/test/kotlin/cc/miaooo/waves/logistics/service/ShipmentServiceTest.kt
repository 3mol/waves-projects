package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.CreateShipmentEventRequest
import cc.miaooo.waves.logistics.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.dto.FreightResponse
import cc.miaooo.waves.logistics.entity.LogisticsChannel
import cc.miaooo.waves.logistics.entity.Shipment
import cc.miaooo.waves.logistics.repository.InMemoryShipmentRepository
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
class ShipmentServiceTest {

    @Mock private lateinit var logisticsChannelService: LogisticsChannelService
    @Mock private lateinit var freightCalculationService: FreightCalculationService
    @Mock private lateinit var eventPublisher: EventPublisher

    private lateinit var shipmentRepository: InMemoryShipmentRepository
    private lateinit var service: ShipmentService

    @BeforeEach
    fun setUp() {
        shipmentRepository = InMemoryShipmentRepository()
        service = ShipmentService(
            shipmentRepository,
            logisticsChannelService,
            freightCalculationService,
            eventPublisher,
        )
    }

    private fun saveShipment(
        code: String,
        status: ShipmentStatus,
        freight: BigDecimal? = null,
    ): Shipment {
        return shipmentRepository.save(
            Shipment().apply {
                shipmentCode = code
                packageCode = "PKG-$code"
                channelCode = "CH-1"
                trackingNo = "TRK-$code"
                this.status = status
                this.freight = freight
            }
        )
    }

    private fun stubChannel(
        code: String = "CH-1",
        enabled: Boolean = true,
        supportedAttributes: List<String> = emptyList(),
        carrier: String = "SF",
    ): LogisticsChannel = LogisticsChannel().apply {
        this.code = code
        this.name = "渠道"
        this.carrier = carrier
        this.enabled = enabled
        this.supportedLogisticsAttributes = supportedAttributes.toMutableList()
    }.also { `when`(logisticsChannelService.findByCode(code)).thenReturn(it) }

    private fun createRequest(
        code: String = "SHP-NEW",
        pkg: String = "PKG-NEW",
        channelCode: String = "CH-1",
        zone: String = "",
        weight: BigDecimal? = null,
        attributes: List<String> = emptyList(),
    ) = CreateShipmentRequest(
        shipmentCode = code,
        packageCode = pkg,
        channelCode = channelCode,
        destinationZone = zone,
        weight = weight,
        logisticsAttributes = attributes,
    )

    private fun anyEvent(): DomainEvent<*, *> =
        any(ShipmentFreightSettlementRequested::class.java) ?: dummySettlementEvent()

    private fun dummySettlementEvent(): DomainEvent<*, *> = ShipmentFreightSettlementRequested(
        "stub",
        SettlementItemPayload(
            itemCode = "stub",
            direction = cc.miaooo.waves.common.enum.SettlementDirection.PAYABLE,
            counterpartyType = cc.miaooo.waves.common.enum.CounterpartyType.LOGISTICS,
            counterpartyCode = "stub",
            sourceType = cc.miaooo.waves.common.enum.SettlementSourceType.SHIPMENT_FREIGHT,
            sourceCode = "stub",
            amount = BigDecimal.ZERO,
        )
    )

    @Test
    fun `stats counts shipments by status and list supports multi-status filtering`() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)
        saveShipment("SHP-2", ShipmentStatus.PICKED_UP)
        saveShipment("SHP-3", ShipmentStatus.IN_TRANSIT)
        saveShipment("SHP-4", ShipmentStatus.COMPLETED)
        saveShipment("SHP-5", ShipmentStatus.EXCEPTION)

        val stats = service.stats()
        assertThat(stats.total).isEqualTo(5)
        assertThat(stats.byStatus[ShipmentStatus.CREATED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.PICKED_UP.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.IN_TRANSIT.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.COMPLETED.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.EXCEPTION.name]).isEqualTo(1)
        assertThat(stats.byStatus[ShipmentStatus.DELIVERED.name]).isEqualTo(0)

        val multi = service.list(
            PageRequest.of(0, 10),
            listOf(ShipmentStatus.PICKED_UP, ShipmentStatus.IN_TRANSIT),
        )
        assertThat(multi.total).isEqualTo(2)
        assertThat(multi.content.map { it.shipmentCode })
            .containsExactlyInAnyOrder("SHP-2", "SHP-3")

        val empty = service.list(PageRequest.of(0, 10), emptyList())
        assertThat(empty.total).isEqualTo(5)
    }

    // —— create 校验分支 ——

    @Test
    @DisplayName("create：运单编码重复时被拒绝 6005")
    fun shouldRejectDuplicateCodeOnCreate() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)

        val e = assertThrows<BusinessException> { service.create(createRequest(code = "SHP-1")) }
        assertEquals(BusinessException.SHIPMENT_CODE_DUPLICATE, e.code)
    }

    @Test
    @DisplayName("create：渠道不存在时被拒绝 6001")
    fun shouldRejectUnknownChannelOnCreate() {
        `when`(logisticsChannelService.findByCode("CH-NOPE")).thenReturn(null)

        val e = assertThrows<BusinessException> { service.create(createRequest(channelCode = "CH-NOPE")) }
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
            service.create(createRequest(attributes = listOf("BATTERY", "LIQUID")))
        }
        assertEquals(BusinessException.LOGISTICS_ATTR_NOT_SUPPORTED, e.code)
    }

    @Test
    @DisplayName("create：包裹已关联运单时被拒绝 6007")
    fun shouldRejectDuplicatedPackageOnCreate() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)
        stubChannel()

        val e = assertThrows<BusinessException> { service.create(createRequest(pkg = "PKG-SHP-1")) }
        assertEquals(BusinessException.PACKAGE_ALREADY_SHIPPED, e.code)
    }

    @Test
    @DisplayName("create：未提供分区时不计算运费，运单成功创建")
    fun shouldCreateWithoutFreight() {
        stubChannel(carrier = "SF")

        val response = service.create(createRequest())

        assertThat(response.status).isEqualTo(ShipmentStatus.CREATED)
        assertThat(response.freight).isNull()
        assertThat(response.trackingNo).startsWith("SF-")
        assertThat(service.findByCode("SHP-NEW")).isNotNull
    }

    @Test
    @DisplayName("create：提供分区与重量时自动计算并写入运费")
    fun shouldAutoCalcFreightOnCreate() {
        stubChannel()
        `when`(
            freightCalculationService.calculate(
                any(CalculateFreightRequest::class.java)
                    ?: CalculateFreightRequest("CH-1", "ZONE-A", BigDecimal.ONE)
            )
        )
            .thenReturn(
                FreightResponse(
                    channelCode = "CH-1",
                    destinationZone = "ZONE-A",
                    weight = BigDecimal("2.0"),
                    freight = BigDecimal("15.50"),
                    templateCode = "FT-1",
                )
            )

        val response = service.create(createRequest(zone = "ZONE-A", weight = BigDecimal("2.0")))

        assertThat(response.freight).isEqualByComparingTo(BigDecimal("15.50"))
    }

    @Test
    @DisplayName("create：运费模板缺失时静默降级为无运费（刻意容忍，非 bug）")
    fun shouldSwallowFreightFailureOnCreate() {
        stubChannel()
        `when`(
            freightCalculationService.calculate(
                any(CalculateFreightRequest::class.java)
                    ?: CalculateFreightRequest("CH-1", "ZONE-A", BigDecimal.ONE)
            )
        )
            .thenThrow(BusinessException(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, "无模板"))

        val response = service.create(createRequest(zone = "ZONE-A", weight = BigDecimal("2.0")))

        // 无匹配模板时运单仍应创建成功，运费留空——上游靠 settlement 补录
        assertThat(response.status).isEqualTo(ShipmentStatus.CREATED)
        assertThat(response.freight).isNull()
    }

    // —— 状态机 ——

    @Test
    @DisplayName("printLabel：已创建运单打单成功")
    fun shouldPrintLabel() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)

        val response = service.printLabel("SHP-1")

        assertThat(response.status).isEqualTo(ShipmentStatus.LABEL_PRINTED)
    }

    @Test
    @DisplayName("printLabel：非创建状态打单被拒绝 6006")
    fun shouldRejectPrintLabelOnInvalidStatus() {
        saveShipment("SHP-1", ShipmentStatus.PICKED_UP)

        val e = assertThrows<BusinessException> { service.printLabel("SHP-1") }
        assertEquals(BusinessException.SHIPMENT_STATUS_INVALID, e.code)
    }

    @Test
    @DisplayName("pickUp：揽收成功并自动记录已揽收事件")
    fun shouldPickUpAndRecordEvent() {
        saveShipment("SHP-1", ShipmentStatus.LABEL_PRINTED)

        val response = service.pickUp("SHP-1")

        assertThat(response.status).isEqualTo(ShipmentStatus.PICKED_UP)
        assertThat(response.events).anyMatch { it.statusCode == "PICKED_UP" && it.description == "已揽收" }
    }

    // —— complete 与运费结算事件 ——

    @Test
    @DisplayName("complete：完成成功且事务发布器发布运费结算事件")
    fun shouldCompleteAndPublishSettlement() {
        saveShipment("SHP-1", ShipmentStatus.DELIVERED, freight = BigDecimal("25.50"))
        `when`(eventPublisher.isTransactional).thenReturn(true)

        val response = service.complete("SHP-1")

        assertThat(response.status).isEqualTo(ShipmentStatus.COMPLETED)
        val captor = ArgumentCaptor.forClass(ShipmentFreightSettlementRequested::class.java)
        verify(eventPublisher, times(1)).publish(captor.capture() ?: dummySettlementEvent())
        assertThat(captor.value.payload.amount).isEqualByComparingTo(BigDecimal("25.50"))
        assertThat(captor.value.payload.counterpartyCode).isEqualTo("CH-1")
        assertThat(captor.value.payload.currencyCode).isEqualTo("CNY")
        assertThat(captor.value.payload.amountBase).isEqualByComparingTo(BigDecimal("25.50"))
    }

    @Test
    @DisplayName("complete：运费为空时不发布结算事件")
    fun shouldSkipSettlementWhenFreightNull() {
        saveShipment("SHP-1", ShipmentStatus.DELIVERED, freight = null)

        service.complete("SHP-1")

        verify(eventPublisher, never()).publish(anyEvent())
    }

    @Test
    @DisplayName("complete：运费为零时不发布结算事件")
    fun shouldSkipSettlementWhenFreightZero() {
        saveShipment("SHP-1", ShipmentStatus.DELIVERED, freight = BigDecimal.ZERO)

        service.complete("SHP-1")

        verify(eventPublisher, never()).publish(anyEvent())
    }

    @Test
    @DisplayName("complete：非事务发布器抛异常被吞掉，主流程仍完成")
    fun shouldSwallowPublishFailureWhenNotTransactional() {
        saveShipment("SHP-1", ShipmentStatus.DELIVERED, freight = BigDecimal("10"))
        `when`(eventPublisher.isTransactional).thenReturn(false)
        `when`(eventPublisher.publish(anyEvent())).thenThrow(RuntimeException("kafka down"))

        val response = service.complete("SHP-1")

        assertThat(response.status).isEqualTo(ShipmentStatus.COMPLETED)
    }

    // —— markException / addEvent ——

    @Test
    @DisplayName("markException：标记异常成功并记录事件，终态运单拒绝标记")
    fun shouldMarkExceptionAndRejectOnTerminal() {
        saveShipment("SHP-1", ShipmentStatus.IN_TRANSIT)

        val response = service.markException("SHP-1", "清关受阻")

        assertThat(response.status).isEqualTo(ShipmentStatus.EXCEPTION)
        assertThat(response.events).anyMatch { it.statusCode == "EXCEPTION" && it.description == "清关受阻" }

        saveShipment("SHP-2", ShipmentStatus.COMPLETED)
        val e = assertThrows<BusinessException> { service.markException("SHP-2", "重复标记") }
        assertEquals(BusinessException.SHIPMENT_STATUS_INVALID, e.code)
    }

    @Test
    @DisplayName("addEvent：按状态码自动推进运单状态，终态运单忽略推进")
    fun shouldAutoAdvanceStatusByEvent() {
        saveShipment("SHP-1", ShipmentStatus.IN_TRANSIT)

        service.addEvent(
            "SHP-1",
            CreateShipmentEventRequest(description = "到达目的国", statusCode = "CUSTOMS_CLEARED"),
        )
        assertThat(service.getByCode("SHP-1").status).isEqualTo(ShipmentStatus.CUSTOMS_CLEARED)

        // 终态（COMPLETED/EXCEPTION）运单记录事件但不推进状态
        saveShipment("SHP-2", ShipmentStatus.COMPLETED)
        service.addEvent(
            "SHP-2",
            CreateShipmentEventRequest(description = "备注事件", statusCode = "IN_TRANSIT"),
        )
        assertThat(service.getByCode("SHP-2").status).isEqualTo(ShipmentStatus.COMPLETED)
    }

    @Test
    @DisplayName("addEvent 与 getByCode 与 listEvents：运单不存在时被拒绝 6004")
    fun shouldRejectUnknownShipment() {
        val e1 = assertThrows<BusinessException> {
            service.addEvent("SHP-NOPE", CreateShipmentEventRequest(description = "x"))
        }
        assertEquals(BusinessException.SHIPMENT_NOT_FOUND, e1.code)

        val e2 = assertThrows<BusinessException> { service.getByCode("SHP-NOPE") }
        assertEquals(BusinessException.SHIPMENT_NOT_FOUND, e2.code)

        val e3 = assertThrows<BusinessException> { service.listEvents("SHP-NOPE") }
        assertEquals(BusinessException.SHIPMENT_NOT_FOUND, e3.code)
    }

    @Test
    @DisplayName("listByPackage：返回该包裹关联的运单")
    fun shouldListByPackage() {
        saveShipment("SHP-1", ShipmentStatus.CREATED)

        val shipments = service.listByPackage("PKG-SHP-1")

        assertThat(shipments.map { it.shipmentCode }).containsExactly("SHP-1")
    }
}
