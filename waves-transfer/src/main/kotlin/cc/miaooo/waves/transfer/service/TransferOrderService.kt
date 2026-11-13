package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.TransferCompleted
import cc.miaooo.waves.common.event.TransferCompletedPayload
import cc.miaooo.waves.common.event.TransferItemSnapshot
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentBoxDto
import cc.miaooo.waves.transfer.dto.AddBoxRequest
import cc.miaooo.waves.transfer.dto.BoxResponse
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchRequest
import cc.miaooo.waves.transfer.dto.DispatchResponse
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.entity.Box
import cc.miaooo.waves.transfer.entity.BoxItem
import cc.miaooo.waves.transfer.entity.TransferItem
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional
class TransferOrderService(
    private val transferOrderRepository: TransferOrderRepository,
    private val boxService: BoxService,
    private val inventoryFeignClient: InventoryFeignClient,
    private val logisticsFeignClient: LogisticsFeignClient,
    private val eventPublisher: EventPublisher
) {

    private val log = LoggerFactory.getLogger(TransferOrderService::class.java)

    fun create(request: CreateTransferOrderRequest): TransferOrderResponse {
        if (transferOrderRepository.existsByCode(request.transferOrderCode)) {
            throw BusinessException(
                BusinessException.TRANSFER_CODE_DUPLICATE,
                "调拨单编码已存在: ${request.transferOrderCode}"
            )
        }
        if (request.fromWarehouseCode == request.toWarehouseCode) {
            throw BusinessException(
                BusinessException.TRANSFER_SAME_WAREHOUSE,
                "源仓库与目标仓库不能相同: ${request.fromWarehouseCode}"
            )
        }
        // 仓库不存在时上游返回 code=5001，unwrapOrThrow 直接抛出（此前响应被整体丢弃、校验形同虚设）
        inventoryFeignClient.getWarehouseByCode(request.fromWarehouseCode).unwrapOrThrow()
        inventoryFeignClient.getWarehouseByCode(request.toWarehouseCode).unwrapOrThrow()

        val order = TransferOrder().apply {
            transferOrderCode = request.transferOrderCode
            fromWarehouseCode = request.fromWarehouseCode
            toWarehouseCode = request.toWarehouseCode
            status = TransferStatus.DRAFT
            remark = request.remark
            items = request.items.map {
                TransferItem(
                    transferOrderCode = request.transferOrderCode,
                    skuCode = it.skuCode,
                    quantity = it.quantity
                )
            }.toMutableList()
        }
        transferOrderRepository.save(order)
        return toResponse(order)
    }

    fun confirm(code: String): TransferOrderResponse {
        val order = getByCodeEntity(code)
        if (order.status != TransferStatus.DRAFT) {
            throw BusinessException(
                BusinessException.TRANSFER_STATUS_INVALID,
                "仅DRAFT状态可审批，当前状态: ${order.status}"
            )
        }
        // 审批前校验源仓可用库存 ≥ 调拨量（库存模块在创建 OB 时不做此校验，必须由调用方保证）
        order.items.forEach { item ->
            // 库存记录不存在（INVENTORY_NOT_FOUND，尚未入库）视为可用 0；其余上游错误透传
            val available = try {
                inventoryFeignClient.getInventory(order.fromWarehouseCode, item.skuCode)
                    .unwrapOrThrow().availableQty
            } catch (e: BusinessException) {
                if (e.code == BusinessException.INVENTORY_NOT_FOUND) 0 else throw e
            }
            if (available < item.quantity) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_AVAILABLE,
                    "源仓可用库存不足: warehouse=${order.fromWarehouseCode}, sku=${item.skuCode}, " +
                        "需要=${item.quantity}, 可用=$available"
                )
            }
        }
        val outboundOrderCode = "OB-TO-${order.transferOrderCode}"
        // 创建失败（如源仓库存不足被 inventory 拒绝）时抛上游错误码，避免调拨单「已确认却未锁库存」
        inventoryFeignClient.createOutboundOrder(
            CreateOutboundOrderRequest(
                outboundOrderCode = outboundOrderCode,
                warehouseCode = order.fromWarehouseCode,
                sourceType = OutboundSourceType.TRANSFER.name,
                sourceCode = order.transferOrderCode,
                items = order.items.map {
                    OutboundOrderItemDto(skuCode = it.skuCode, quantity = it.quantity)
                }
            )
        ).unwrapOrThrow()
        order.outboundOrderCode = outboundOrderCode
        order.status = TransferStatus.CONFIRMED
        order.confirmedAt = LocalDateTime.now()
        return toResponse(order)
    }

    fun addBox(code: String, request: AddBoxRequest): TransferOrderResponse {
        val order = getByCodeEntity(code)
        if (order.status != TransferStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.TRANSFER_STATUS_INVALID,
                "仅CONFIRMED状态可装箱，当前状态: ${order.status}"
            )
        }
        if (boxService.findByCode(request.boxCode) != null) {
            throw BusinessException(
                BusinessException.BOX_CODE_DUPLICATE,
                "箱号已存在: ${request.boxCode}"
            )
        }
        // 校验 SKU 在调拨明细内 + 累计不超额
        val packedBySku = mutableMapOf<String, Int>()
        order.boxes.flatMap { it.items }.forEach { bi ->
            packedBySku[bi.skuCode] = (packedBySku[bi.skuCode] ?: 0) + bi.quantity
        }
        request.items.forEach { sq ->
            val item = order.items.firstOrNull { it.skuCode == sq.skuCode }
                ?: throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "SKU 不在调拨明细内: ${sq.skuCode}"
                )
            val newTotal = (packedBySku[sq.skuCode] ?: 0) + sq.quantity
            if (newTotal > item.quantity) {
                throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "装箱超过调拨量: SKU=${sq.skuCode}, 已装=${packedBySku[sq.skuCode] ?: 0}, 本箱=${sq.quantity}, 总量=${item.quantity}"
                )
            }
            packedBySku[sq.skuCode] = newTotal
        }

        val box = Box().apply {
            this.boxCode = request.boxCode
            this.transferOrderCode = order.transferOrderCode
            this.items = request.items.map {
                BoxItem(
                    skuCode = it.skuCode,
                    quantity = it.quantity
                )
            }.toMutableList()
        }
        boxService.save(box)
        order.boxes.add(box)
        return toResponse(order)
    }

    fun dispatch(request: DispatchRequest): DispatchResponse {
        if (request.boxCodes.toSet().size != request.boxCodes.size) {
            throw BusinessException(
                BusinessException.BOX_CODE_DUPLICATE,
                "交运箱号重复"
            )
        }
        val boxes = request.boxCodes.map { boxCode ->
            val box = boxService.getByCode(boxCode)
            if (box.status != BoxStatus.CREATED) {
                throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "仅CREATED箱可交运，箱号=${box.boxCode}，当前=${box.status}"
                )
            }
            box
        }
        // 校验所有 box 属于调拨且目标仓一致
        val transfersByCode = mutableMapOf<String, TransferOrder>()
        boxes.forEach { box ->
            val order = transferOrderRepository.findByCode(box.transferOrderCode)
                ?: throw BusinessException(
                    BusinessException.TRANSFER_NOT_FOUND,
                    "箱号所属调拨不存在: ${box.transferOrderCode}"
                )
            if (order.status != TransferStatus.CONFIRMED && order.status != TransferStatus.DISPATCHING) {
                throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "调拨单状态不允许交运: ${order.transferOrderCode}, 当前=${order.status}"
                )
            }
            transfersByCode[order.transferOrderCode] = order
        }
        val destinationWarehouseCode = transfersByCode.values.map { it.toWarehouseCode }.distinct()
        if (destinationWarehouseCode.size != 1) {
            throw BusinessException(
                BusinessException.DISPATCH_DESTINATION_MISMATCH,
                "交运箱目标仓不一致: ${destinationWarehouseCode.joinToString(", ")}"
            )
        }
        val toWarehouse = destinationWarehouseCode.single()

        // 聚合本批明细（按 SKU 合并）
        val aggregated = mutableMapOf<String, Int>()
        boxes.flatMap { it.items }.forEach { bi ->
            aggregated[bi.skuCode] = (aggregated[bi.skuCode] ?: 0) + bi.quantity
        }
        val aggregatedItems = aggregated.map { (sku, qty) -> SkuQty(sku, qty) }

        // ① 部分确认每个调拨的源 OB（按调拨维度）
        transfersByCode.values.forEach { order ->
            val obCode = order.outboundOrderCode
                ?: throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "调拨单未创建出库单: ${order.transferOrderCode}"
                )
            val itemsForThisTransfer = boxes
                .filter { it.transferOrderCode == order.transferOrderCode }
                .flatMap { it.items }
                .fold(mutableMapOf<String, Int>()) { acc, bi ->
                    acc[bi.skuCode] = (acc[bi.skuCode] ?: 0) + bi.quantity
                    acc
                }
                .map { (sku, qty) -> SkuQty(sku, qty) }
            inventoryFeignClient.confirmPartialOutboundOrder(
                code = obCode,
                request = cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest(itemsForThisTransfer)
            ).unwrapOrThrow()
        }

        // ② 物流创建多箱货件 → 获得 shipmentCode + trackingNo
        val shipmentCode = "MPS-${System.currentTimeMillis()}"
        val logisticsResp = logisticsFeignClient.createMultiPackageShipment(
            CreateMultiPackageShipmentRequest(
                shipmentCode = shipmentCode,
                boxes = boxes.map { box ->
                    MultiPackageShipmentBoxDto(
                        boxCode = box.boxCode,
                        transferOrderCode = box.transferOrderCode,
                        items = box.items.map { SkuQty(it.skuCode, it.quantity) }
                    )
                },
                destinationWarehouseCode = toWarehouse,
                channelCode = request.channelCode,
                destinationCountry = request.destinationCountry,
                destinationZone = request.destinationZone,
                weight = request.weight,
                logisticsAttributes = request.logisticsAttributes
            )
        )
        val created = logisticsResp.unwrapOrThrow()
        val actualShipmentCode = created.shipmentCode
        val trackingNo = created.trackingNo

        // ②b 在目标仓创建 InboundOrder（编码 IB-MPS-{shipmentCode}）—— 记录在途
        inventoryFeignClient.createInboundOrder(
            CreateInboundOrderRequest(
                inboundOrderCode = "IB-MPS-$actualShipmentCode",
                warehouseCode = toWarehouse,
                sourceType = "TRANSFER",
                sourceCode = actualShipmentCode,
                items = aggregatedItems.map { InboundOrderItemDto(it.skuCode, it.quantity) }
            )
        ).unwrapOrThrow()

        // ④ 回填 Box
        boxes.forEach { boxService.markDispatched(it, actualShipmentCode) }

        // ⑤ 推进状态
        transfersByCode.keys.forEach { refreshStatus(it) }

        return DispatchResponse(shipmentCode = actualShipmentCode, trackingNo = trackingNo)
    }

    fun cancel(code: String): TransferOrderResponse {
        val order = getByCodeEntity(code)
        if (order.status != TransferStatus.DRAFT && order.status != TransferStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.TRANSFER_STATUS_INVALID,
                "仅DRAFT/CONFIRMED状态可取消，当前状态: ${order.status}"
            )
        }
        if (order.status == TransferStatus.CONFIRMED) {
            val obCode = order.outboundOrderCode
            if (obCode != null) {
                try {
                    inventoryFeignClient.cancelOutboundOrder(obCode)
                } catch (e: Exception) {
                    log.warn("取消出库单失败（继续取消调拨）: OB=$obCode, ${e.message}")
                }
            }
        }
        order.status = TransferStatus.CANCELLED
        order.cancelledAt = LocalDateTime.now()
        return toResponse(order)
    }

    fun refreshStatus(code: String) {
        val order = transferOrderRepository.findByCode(code) ?: return
        val boxes = order.boxes
        val previousStatus = order.status

        order.status = when {
            boxes.isNotEmpty() && boxes.all { it.status == BoxStatus.DELIVERED } -> TransferStatus.COMPLETED
            boxes.isNotEmpty() && boxes.all { it.status != BoxStatus.CREATED } &&
                boxes.any { it.status == BoxStatus.DISPATCHED } -> TransferStatus.IN_TRANSIT
            boxes.any { it.status != BoxStatus.CREATED } -> TransferStatus.DISPATCHING
            else -> order.status
        }

        // 派发量 / 签收量（由 Box 推导）
        order.items.forEach { item ->
            item.dispatchedQuantity = boxes
                .filter { it.status != BoxStatus.CREATED }
                .flatMap { it.items }
                .filter { it.skuCode == item.skuCode }
                .sumOf { it.quantity }
            item.deliveredQuantity = boxes
                .filter { it.status == BoxStatus.DELIVERED }
                .flatMap { it.items }
                .filter { it.skuCode == item.skuCode }
                .sumOf { it.quantity }
        }

        if (previousStatus != TransferStatus.COMPLETED && order.status == TransferStatus.COMPLETED) {
            order.completedAt = LocalDateTime.now()
            publishTransferCompleted(order)
        }
    }

    fun getByCode(code: String): TransferOrderResponse = toResponse(getByCodeEntity(code))

    fun list(pageable: Pageable): PageResponse<TransferOrderResponse> =
        transferOrderRepository.findAll(pageable).toResponse(::toResponse)

    private fun getByCodeEntity(code: String): TransferOrder = transferOrderRepository.findByCode(code)
        ?: throw BusinessException(BusinessException.TRANSFER_NOT_FOUND, "调拨单不存在: $code")

    private fun publishTransferCompleted(order: TransferOrder) {
        try {
            val payload = TransferCompletedPayload(
                transferOrderCode = order.transferOrderCode,
                fromWarehouseCode = order.fromWarehouseCode,
                toWarehouseCode = order.toWarehouseCode,
                items = order.items.map { TransferItemSnapshot(it.skuCode, it.quantity) }
            )
            eventPublisher.publish(TransferCompleted(order.transferOrderCode, payload))
        } catch (e: Exception) {
            log.warn("发布调拨完成事件失败（不影响主流程）: TO=${order.transferOrderCode}, ${e.message}")
        }
    }

    private fun toResponse(order: TransferOrder): TransferOrderResponse = TransferOrderResponse(
        id = order.id,
        transferOrderCode = order.transferOrderCode,
        fromWarehouseCode = order.fromWarehouseCode,
        toWarehouseCode = order.toWarehouseCode,
        status = order.status,
        outboundOrderCode = order.outboundOrderCode,
        remark = order.remark,
        items = order.items.map {
            cc.miaooo.waves.transfer.dto.TransferItemResponse(
                skuCode = it.skuCode,
                quantity = it.quantity,
                dispatchedQuantity = it.dispatchedQuantity,
                deliveredQuantity = it.deliveredQuantity
            )
        },
        boxes = order.boxes.map { toBoxResponse(it) },
        confirmedAt = order.confirmedAt,
        completedAt = order.completedAt,
        cancelledAt = order.cancelledAt
    )

    fun toBoxResponse(b: Box): BoxResponse = BoxResponse(
        id = b.id,
        boxCode = b.boxCode,
        transferOrderCode = b.transferOrderCode,
        status = b.status,
        shipmentCode = b.shipmentCode,
        items = b.items.map { cc.miaooo.waves.transfer.dto.BoxItemResponse(it.skuCode, it.quantity) },
        dispatchedAt = b.dispatchedAt,
        deliveredAt = b.deliveredAt
    )
}
