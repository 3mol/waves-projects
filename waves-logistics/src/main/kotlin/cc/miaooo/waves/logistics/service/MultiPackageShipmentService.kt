package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.ShipmentStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.ShipmentBoxPayload
import cc.miaooo.waves.common.event.ShipmentCompleted
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.dto.DeliverBoxRequest
import cc.miaooo.waves.logistics.dto.MultiPackageShipmentBoxItemResponse
import cc.miaooo.waves.logistics.dto.MultiPackageShipmentBoxResponse
import cc.miaooo.waves.logistics.dto.MultiPackageShipmentResponse
import cc.miaooo.waves.logistics.entity.MultiPackageShipment
import cc.miaooo.waves.logistics.entity.MultiPackageShipmentBox
import cc.miaooo.waves.logistics.entity.MultiPackageShipmentBoxItem
import cc.miaooo.waves.logistics.repository.MultiPackageShipmentRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.random.Random

@Service
@Transactional
class MultiPackageShipmentService(
    private val multiPackageShipmentRepository: MultiPackageShipmentRepository,
    private val logisticsChannelService: LogisticsChannelService,
    private val freightCalculationService: FreightCalculationService,
    private val eventPublisher: EventPublisher
) {

    private val log = LoggerFactory.getLogger(MultiPackageShipmentService::class.java)

    fun create(request: CreateMultiPackageShipmentRequest): MultiPackageShipmentResponse {
        if (multiPackageShipmentRepository.existsByCode(request.shipmentCode)) {
            throw BusinessException(
                BusinessException.SHIPMENT_CODE_DUPLICATE,
                "货件编码已存在: ${request.shipmentCode}"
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

        // Box codes must be unique within this shipment AND globally
        val boxCodesInRequest = request.boxes.map { it.boxCode }
        if (boxCodesInRequest.toSet().size != boxCodesInRequest.size) {
            throw BusinessException(
                BusinessException.BOX_CODE_DUPLICATE,
                "货件内箱号重复"
            )
        }
        if (multiPackageShipmentRepository.existsAnyBoxCode(boxCodesInRequest.toSet())) {
            throw BusinessException(
                BusinessException.BOX_CODE_DUPLICATE,
                "箱号已存在: ${boxCodesInRequest.joinToString(", ")}"
            )
        }

        val shipment = MultiPackageShipment().apply {
            shipmentCode = request.shipmentCode
            channelCode = request.channelCode
            trackingNo = generateTrackingNo(channel.carrier)
            destinationWarehouseCode = request.destinationWarehouseCode
            destinationCountry = request.destinationCountry
            destinationZone = request.destinationZone
            weight = request.weight
            logisticsAttributes = request.logisticsAttributes.toMutableList()
            status = ShipmentStatus.CREATED
            boxes = request.boxes.map { boxReq ->
                MultiPackageShipmentBox(
                    boxCode = boxReq.boxCode,
                    transferOrderCode = boxReq.transferOrderCode,
                    status = BoxStatus.CREATED,
                    items = boxReq.items.map { sq ->
                        MultiPackageShipmentBoxItem(
                            skuCode = sq.skuCode,
                            quantity = sq.quantity
                        )
                    }.toMutableList()
                )
            }.toMutableList()
        }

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

        multiPackageShipmentRepository.save(shipment)
        return toResponse(shipment)
    }

    fun getByCode(code: String): MultiPackageShipmentResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "货件不存在: $code")
        return toResponse(s)
    }

    fun list(
        pageable: Pageable,
        statuses: List<ShipmentStatus>? = null,
    ): PageResponse<MultiPackageShipmentResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            multiPackageShipmentRepository.findAll(pageable)
        } else {
            multiPackageShipmentRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = ShipmentStatus.entries.associate {
            it.name to multiPackageShipmentRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun dispatch(code: String): MultiPackageShipmentResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "货件不存在: $code")
        if (s.status != ShipmentStatus.CREATED) {
            throw BusinessException(
                BusinessException.SHIPMENT_STATUS_INVALID,
                "仅CREATED状态可发运，当前状态: ${s.status}"
            )
        }
        s.status = ShipmentStatus.IN_TRANSIT
        s.dispatchedAt = LocalDateTime.now()
        s.boxes.forEach { box ->
            box.status = BoxStatus.DISPATCHED
            box.dispatchedAt = s.dispatchedAt
        }
        return toResponse(s)
    }

    fun deliverBox(code: String, request: DeliverBoxRequest): MultiPackageShipmentResponse {
        val s = findByCode(code)
            ?: throw BusinessException(BusinessException.SHIPMENT_NOT_FOUND, "货件不存在: $code")
        if (s.status != ShipmentStatus.IN_TRANSIT) {
            throw BusinessException(
                BusinessException.SHIPMENT_STATUS_INVALID,
                "仅IN_TRANSIT状态可交付单箱，当前状态: ${s.status}"
            )
        }
        val box = s.boxes.firstOrNull { it.boxCode == request.boxCode }
            ?: throw BusinessException(
                BusinessException.BOX_NOT_FOUND,
                "箱号不在货件内: ${request.boxCode}"
            )
        if (box.status != BoxStatus.DISPATCHED) {
            throw BusinessException(
                BusinessException.SHIPMENT_STATUS_INVALID,
                "仅DISPATCHED箱子可交付，当前状态: ${box.status}"
            )
        }
        box.status = BoxStatus.DELIVERED
        box.deliveredAt = LocalDateTime.now()

        // 所有箱子交付完毕 → 货件 COMPLETED + 发布事件
        if (s.boxes.all { it.status == BoxStatus.DELIVERED }) {
            s.status = ShipmentStatus.COMPLETED
            s.completedAt = LocalDateTime.now()
            publishShipmentCompleted(s)
        }
        return toResponse(s)
    }

    fun findByCode(code: String): MultiPackageShipment? =
        multiPackageShipmentRepository.findByCode(code)

    private fun publishShipmentCompleted(s: MultiPackageShipment) {
        val payload = ShipmentCompletedPayload(
            shipmentCode = s.shipmentCode,
            destinationWarehouseCode = s.destinationWarehouseCode,
            boxes = s.boxes.map { box ->
                ShipmentBoxPayload(
                    boxCode = box.boxCode,
                    transferOrderCode = box.transferOrderCode,
                    items = box.items.map {
                        TransferItemSnapshot(skuCode = it.skuCode, quantity = it.quantity)
                    }
                )
            }
        )
        val event = ShipmentCompleted(s.shipmentCode, payload)
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            try {
                eventPublisher.publish(event)
            } catch (e: Exception) {
                log.warn("发布货件完成事件失败（不影响主流程）: MPS=${s.shipmentCode}, ${e.message}")
            }
        }
    }

    private fun generateTrackingNo(carrier: String): String {
        val prefix = carrier.uppercase().take(3)
        val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
        val rand = Random.nextInt(1000, 9999)
        return "$prefix-MPS-$ts-$rand"
    }

    fun toResponse(s: MultiPackageShipment): MultiPackageShipmentResponse = MultiPackageShipmentResponse(
        id = s.id,
        shipmentCode = s.shipmentCode,
        channelCode = s.channelCode,
        trackingNo = s.trackingNo,
        destinationWarehouseCode = s.destinationWarehouseCode,
        destinationCountry = s.destinationCountry,
        destinationZone = s.destinationZone,
        weight = s.weight?.setScale(2, RoundingMode.HALF_UP),
        freight = s.freight?.setScale(2, RoundingMode.HALF_UP),
        logisticsAttributes = s.logisticsAttributes.toList(),
        status = s.status,
        boxes = s.boxes.map { toBoxResponse(it) },
        dispatchedAt = s.dispatchedAt,
        completedAt = s.completedAt
    )

    private fun toBoxResponse(b: MultiPackageShipmentBox): MultiPackageShipmentBoxResponse =
        MultiPackageShipmentBoxResponse(
            id = b.id ?: 0,
            boxCode = b.boxCode,
            transferOrderCode = b.transferOrderCode,
            status = b.status,
            items = b.items.map {
                MultiPackageShipmentBoxItemResponse(
                    id = it.id ?: 0,
                    skuCode = it.skuCode,
                    quantity = it.quantity
                )
            },
            dispatchedAt = b.dispatchedAt,
            deliveredAt = b.deliveredAt
        )
}
