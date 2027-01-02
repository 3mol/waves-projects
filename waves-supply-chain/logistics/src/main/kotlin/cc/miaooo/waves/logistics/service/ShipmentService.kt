package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.event.ShipmentFreightSettlementRequested
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.CreateShipmentEventRequest
import cc.miaooo.waves.logistics.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.dto.ShipmentEventResponse
import cc.miaooo.waves.logistics.dto.ShipmentResponse
import cc.miaooo.waves.logistics.entity.Shipment
import cc.miaooo.waves.logistics.entity.ShipmentEvent
import cc.miaooo.waves.logistics.repository.ShipmentRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

@Service
@Transactional
class ShipmentService(
    private val shipmentRepository: ShipmentRepository,
    private val logisticsChannelService: LogisticsChannelService,
    private val freightCalculationService: FreightCalculationService,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(ShipmentService::class.java)

    fun create(request: CreateShipmentRequest): ShipmentResponse {
        if (shipmentRepository.existsByCode(request.shipmentCode)) {
            throw BusinessException(
                BusinessException.SHIPMENT_CODE_DUPLICATE,
                "运单编码已存在: ${request.shipmentCode}"
            )
        }
        val channel = logisticsChannelService.findByCode(request.channelCode)
            ?: throw BusinessException(
                BusinessException.CHANNEL_NOT_FOUND,
                "渠道不存在: ${request.channelCode}"
            )
        if (!channel.enabled) {
            throw BusinessException(
                BusinessException.CHANNEL_DISABLED,
                "渠道已停用: ${request.channelCode}"
            )
        }
        if (channel.supportedLogisticsAttributes.isNotEmpty()) {
            val unsupported = request.logisticsAttributes - channel.supportedLogisticsAttributes.toSet()
            if (unsupported.isNotEmpty()) {
                throw BusinessException(
                    BusinessException.LOGISTICS_ATTR_NOT_SUPPORTED,
                    "物流属性不被渠道支持: ${unsupported.joinToString(", ")}"
                )
            }
        }
        if (shipmentRepository.existsByPackageCode(request.packageCode)) {
            throw BusinessException(
                BusinessException.PACKAGE_ALREADY_SHIPPED,
                "包裹已关联运单: ${request.packageCode}"
            )
        }

        val shipment = Shipment().apply {
            shipmentCode = request.shipmentCode
            packageCode = request.packageCode
            channelCode = request.channelCode
            trackingNo = generateTrackingNo(channel.carrier)
            status = ShipmentStatus.CREATED
            destinationCountry = request.destinationCountry
            destinationZone = request.destinationZone
            weight = request.weight
            currencyCode = request.currencyCode.trim().uppercase().ifEmpty { "CNY" }
            logisticsAttributes = request.logisticsAttributes.toMutableList()
        }

        // Auto-calculate freight if zone + weight provided; leave null if no template matches
        if (request.destinationZone.isNotBlank() && request.weight != null) {
            try {
                val calc = freightCalculationService.calculate(
                    CalculateFreightRequest(
                        channelCode = request.channelCode,
                        destinationZone = request.destinationZone,
                        weight = request.weight
                    )
                )
                shipment.freight = calc.freight
            } catch (_: BusinessException) {
                // No matching template — shipment still valid, freight stays null
            }
        }

        shipmentRepository.save(shipment)
        return toResponse(shipment)
    }

    fun getByCode(code: String): ShipmentResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "运单不存在: $code")
        return toResponse(s)
    }

    fun list(
        pageable: Pageable,
        statuses: List<ShipmentStatus>? = null,
    ): PageResponse<ShipmentResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            shipmentRepository.findAll(pageable)
        } else {
            shipmentRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = ShipmentStatus.entries.associate {
            it.name to shipmentRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun listByPackage(packageCode: String): List<ShipmentResponse> =
        shipmentRepository.listByPackageCode(packageCode).map { toResponse(it) }

    fun printLabel(code: String): ShipmentResponse = transition(code, setOf(ShipmentStatus.CREATED)) {
        it.status = ShipmentStatus.LABEL_PRINTED
    }

    fun pickUp(code: String): ShipmentResponse = transition(code, setOf(ShipmentStatus.LABEL_PRINTED)) {
        it.status = ShipmentStatus.PICKED_UP
        addEventInternal(
            it,
            CreateShipmentEventRequest(
                eventTime = LocalDateTime.now(),
                location = "",
                description = "已揽收",
                statusCode = "PICKED_UP"
            )
        )
    }

    fun complete(code: String): ShipmentResponse = transition(code, setOf(ShipmentStatus.DELIVERED)) {
        it.status = ShipmentStatus.COMPLETED
        generateFreightSettlement(it)
    }

    private fun generateFreightSettlement(shipment: Shipment) {
        val freight = shipment.freight ?: return
        if (freight.compareTo(BigDecimal.ZERO) <= 0) return
        val normalizedCurrency = shipment.currencyCode.trim().uppercase().ifEmpty { "CNY" }
        val payload = SettlementItemPayload(
            itemCode = "SI-SHP-${shipment.shipmentCode}",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.LOGISTICS,
            counterpartyCode = shipment.channelCode,
            sourceType = SettlementSourceType.SHIPMENT_FREIGHT,
            sourceCode = shipment.shipmentCode,
            amount = freight,
            quantity = shipment.weight,
            unitPrice = null,
            remark = "运单完成自动生成: ${shipment.shipmentCode}",
            currencyCode = normalizedCurrency,
            exchangeRate = BigDecimal.ONE,
            amountBase = if (normalizedCurrency == "CNY") freight else null,
        )
        val event = ShipmentFreightSettlementRequested(shipment.shipmentCode, payload)
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            try {
                eventPublisher.publish(event)
            } catch (e: Exception) {
                log.warn("发布运费结算事件失败（不影响主流程）: SHP=${shipment.shipmentCode}, ${e.message}")
            }
        }
    }

    fun markException(code: String, description: String): ShipmentResponse =
        transition(code, ShipmentStatus.entries.filter { it != ShipmentStatus.COMPLETED && it != ShipmentStatus.EXCEPTION }.toSet()) {
            it.status = ShipmentStatus.EXCEPTION
            addEventInternal(
                it,
                CreateShipmentEventRequest(
                    eventTime = LocalDateTime.now(),
                    location = "",
                    description = description,
                    statusCode = "EXCEPTION"
                )
            )
        }

    fun addEvent(code: String, request: CreateShipmentEventRequest): ShipmentEventResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "运单不存在: $code")
        val event = addEventInternal(s, request)
        // Auto-advance shipment status based on statusCode
        request.statusCode?.let { statusCode ->
            ShipmentStatus.entries.find { it.name == statusCode }?.let { newStatus ->
                if (s.status != ShipmentStatus.COMPLETED && s.status != ShipmentStatus.EXCEPTION) {
                    s.status = newStatus
                }
            }
        }
        return toEventResponse(event)
    }

    fun listEvents(code: String): List<ShipmentEventResponse> {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "运单不存在: $code")
        return s.events.map { toEventResponse(it) }
    }

    fun findByCode(code: String): Shipment? = shipmentRepository.findByCode(code)

    private fun addEventInternal(s: Shipment, request: CreateShipmentEventRequest): ShipmentEvent {
        val event = ShipmentEvent(
            shipmentCode = s.shipmentCode,
            eventTime = request.eventTime,
            location = request.location,
            description = request.description,
            statusCode = request.statusCode
        )
        s.events.add(event)
        return event
    }

    private fun transition(code: String, allowed: Set<ShipmentStatus>, block: (Shipment) -> Unit): ShipmentResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "运单不存在: $code")
        if (s.status !in allowed) {
            throw BusinessException(
                BusinessException.SHIPMENT_STATUS_INVALID,
                "当前状态 ${s.status} 不允许此操作，允许状态: ${allowed.joinToString(", ")}"
            )
        }
        block(s)
        return toResponse(s)
    }

    private fun generateTrackingNo(carrier: String): String {
        val prefix = carrier.uppercase().take(3)
        val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
        val rand = Random.nextInt(1000, 9999)
        return "$prefix-$ts-$rand"
    }

    fun toResponse(s: Shipment): ShipmentResponse = ShipmentResponse(
        id = s.id,
        shipmentCode = s.shipmentCode,
        packageCode = s.packageCode,
        channelCode = s.channelCode,
        trackingNo = s.trackingNo,
        status = s.status,
        freight = s.freight?.setScale(2, RoundingMode.HALF_UP),
        currencyCode = s.currencyCode,
        destinationCountry = s.destinationCountry,
        destinationZone = s.destinationZone,
        weight = s.weight?.setScale(2, RoundingMode.HALF_UP),
        logisticsAttributes = s.logisticsAttributes.toList(),
        events = s.events.map { toEventResponse(it) },
        createdAt = s.createdAt,
        updatedAt = s.updatedAt,
    )

    private fun toEventResponse(e: ShipmentEvent): ShipmentEventResponse = ShipmentEventResponse(
        id = e.id ?: 0,
        shipmentCode = e.shipmentCode,
        eventTime = e.eventTime,
        location = e.location,
        description = e.description,
        statusCode = e.statusCode
    )
}
