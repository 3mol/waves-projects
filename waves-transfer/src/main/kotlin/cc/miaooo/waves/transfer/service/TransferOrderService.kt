package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.event.EventPublisher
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
import cc.miaooo.waves.transfer.dto.CancelItemsRequest
import cc.miaooo.waves.transfer.dto.CancelTransferRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.DispatchRequest
import cc.miaooo.waves.transfer.dto.DispatchResponse
import cc.miaooo.waves.transfer.dto.ReplaceItemsRequest
import cc.miaooo.waves.transfer.dto.TransferFlowResponse
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.entity.Box
import cc.miaooo.waves.transfer.entity.BoxItem
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.QuantityFlowKind
import cc.miaooo.waves.transfer.entity.TransferCancelType
import cc.miaooo.waves.transfer.entity.TransferOrder
import cc.miaooo.waves.transfer.entity.WarehouseSkuKey
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import cc.miaooo.waves.transfer.repository.TransferPlanRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 调拨单应用服务（#43 目标态）：加载聚合 → 调命令 → ACL 编排 → 保存 → 事务提交后发布事件。
 * refreshStatus 已删除：状态推导全部收口聚合命令（02 文档 §5）。
 */
@Service
@Transactional
class TransferOrderService(
    private val transferOrderRepository: TransferOrderRepository,
    private val transferPlanRepository: TransferPlanRepository,
    private val boxService: BoxService,
    private val planQuotaGuard: PlanQuotaGuard,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val inventoryFeignClient: InventoryFeignClient,
    private val logisticsFeignClient: LogisticsFeignClient,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(TransferOrderService::class.java)

    fun create(request: CreateTransferOrderRequest): TransferOrderResponse {
        if (transferOrderRepository.existsByCode(request.transferOrderCode)) {
            throw BusinessException(
                BusinessException.TRANSFER_CODE_DUPLICATE,
                "调拨单编码已存在: ${request.transferOrderCode}"
            )
        }
        // 仓库不存在时上游返回 code=5001，unwrapOrThrow 直接抛出（C1-3 ② 应用层校验后传入）
        inventoryFeignClient.getWarehouseByCode(request.fromWarehouseCode).unwrapOrThrow()
        inventoryFeignClient.getWarehouseByCode(request.toWarehouseCode).unwrapOrThrow()

        val order = TransferOrder.create(
            transferOrderCode = request.transferOrderCode,
            transferPlanCode = request.transferPlanCode,
            fromWarehouseCode = request.fromWarehouseCode,
            toWarehouseCode = request.toWarehouseCode,
            items = request.items.map { SkuQty(it.skuCode, it.quantity) },
            remark = request.remark,
        )
        return toResponse(transferOrderRepository.save(order))
    }

    /** DRAFT 整行替换（02 文档 §5 replaceItems；重建即重置该行全部流水） */
    fun replaceItems(code: String, request: ReplaceItemsRequest): TransferOrderResponse =
        runOrderCommand(code) { order ->
            order.replaceItems(request.transferPlanCode, request.items.map { SkuQty(it.skuCode, it.quantity) })
        }

    /**
     * 确认：planCode 粒度锁内做额度校验（INV-G1，D4 锁内重读），
     * 通过后先建出库单（失败透传上游码，本地不落 CONFIRMED），再执行聚合命令。
     * 旧「逐 item 预查可用库存」已删除：锁库与不足校验是出库单创建的职责（5004 透传）。
     */
    fun confirm(code: String): TransferOrderResponse {
        val draft = getByCodeEntity(code)
        val planCode = draft.transferPlanCode
            ?: throw BusinessException(
                BusinessException.TRANSFER_PLAN_QUOTA_INSUFFICIENT,
                "调拨单未关联计划，confirm 必须命中计划: $code"
            )
        return aggregateLockRegistry.withCodeLock(planCode) {
            val order = getByCodeEntity(code) // 锁内重读
            val plan = transferPlanRepository.findByCode(order.transferPlanCode!!)
                ?: throw BusinessException(
                    BusinessException.TRANSFER_PLAN_NOT_FOUND,
                    "调拨计划不存在: ${order.transferPlanCode}"
                )
            planQuotaGuard.checkConfirmable(
                plan,
                order.items.associate {
                    WarehouseSkuKey(order.toWarehouseCode, it.skuCode) to it.plannedQty
                },
            )
            val outboundOrderCode = "OB-TO-${order.transferOrderCode}"
            inventoryFeignClient.createOutboundOrder(
                CreateOutboundOrderRequest(
                    outboundOrderCode = outboundOrderCode,
                    warehouseCode = order.fromWarehouseCode,
                    sourceType = OutboundSourceType.TRANSFER.name,
                    sourceCode = order.transferOrderCode,
                    items = order.items.map {
                        OutboundOrderItemDto(skuCode = it.skuCode, quantity = it.plannedQty)
                    },
                )
            ).unwrapOrThrow()
            order.confirm(Operator())
            order.recordOutbound(outboundOrderCode)
            val saved = transferOrderRepository.save(order)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
            toResponse(saved)
        }
    }

    /** 整单取消：CONFIRMED 后取消需释放出库单锁定；5013（OB 已取消）视为成功（幂等口径） */
    fun cancel(code: String, request: CancelTransferRequest?): TransferOrderResponse =
        runOrderCommand(code) { order ->
            val obCode = order.outboundOrderCode
            order.cancel(request?.reason ?: "", Operator())
            if (!obCode.isNullOrEmpty()) {
                try {
                    inventoryFeignClient.cancelOutboundOrder(obCode).unwrapOrThrow()
                } catch (e: BusinessException) {
                    if (e.code != BusinessException.OB_STATUS_INVALID) throw e
                }
            }
        }

    /**
     * 部分取消（02 文档 §5）：ACL 方案 A —— 未交运时取消旧出库单、按剩余量重建
     * OB-TO-{code}-R{n}（order 域先例；R3 与 inventory 域对齐后可切换减量接口）。
     */
    fun cancelItems(code: String, request: CancelItemsRequest): TransferOrderResponse =
        runOrderCommand(code) { order ->
            val obCode = order.outboundOrderCode
            order.cancelItems(request.items, request.reason ?: "", Operator())
            if (!obCode.isNullOrEmpty() && order.totalDispatched() == 0) {
                try {
                    inventoryFeignClient.cancelOutboundOrder(obCode).unwrapOrThrow()
                } catch (e: BusinessException) {
                    if (e.code != BusinessException.OB_STATUS_INVALID) throw e
                }
                val remaining = order.items.mapNotNull { item ->
                    val qty = order.balanceOf(item.skuCode).remainingQty
                    if (qty > 0) OutboundOrderItemDto(item.skuCode, qty) else null
                }
                if (remaining.isNotEmpty()) {
                    // cancelItems 已追加本次 PARTIAL 留痕，计数即含本次（首次部分取消 → R1）
                    val rebuilds = order.cancelDetails.count { it.type == TransferCancelType.PARTIAL }
                    val newObCode = "OB-TO-${order.transferOrderCode}-R$rebuilds"
                    inventoryFeignClient.createOutboundOrder(
                        CreateOutboundOrderRequest(
                            outboundOrderCode = newObCode,
                            warehouseCode = order.fromWarehouseCode,
                            sourceType = OutboundSourceType.TRANSFER.name,
                            sourceCode = order.transferOrderCode,
                            items = remaining,
                        )
                    ).unwrapOrThrow()
                    order.replaceOutbound(newObCode)
                } else {
                    order.replaceOutbound("") // 余量为 0：出库单已全量释放
                }
            }
        }

    /** 旧装箱路径（#44 迁入履约聚合）：额度上限 = planned − cancelled（流水投影） */
    fun addBox(code: String, request: AddBoxRequest): TransferOrderResponse =
        runOrderCommand(code) { order ->
            if (order.status != cc.miaooo.waves.common.enum.TransferStatus.CONFIRMED) {
                throw BusinessException(
                    BusinessException.TRANSFER_STATUS_INVALID,
                    "仅CONFIRMED状态可装箱，当前状态: ${order.status}"
                )
            }
            if (boxService.findByCode(request.boxCode) != null) {
                throw BusinessException(BusinessException.BOX_CODE_DUPLICATE, "箱号已存在: ${request.boxCode}")
            }
            val packedBySku = mutableMapOf<String, Int>()
            order.boxes.flatMap { it.items }.forEach { bi ->
                packedBySku[bi.skuCode] = (packedBySku[bi.skuCode] ?: 0) + bi.quantity
            }
            request.items.forEach { sq ->
                val balance = order.balanceOf(sq.skuCode)
                val allowed = balance.qtyOf(QuantityFlowKind.PLANNED) - balance.qtyOf(QuantityFlowKind.CANCELLED)
                val newTotal = (packedBySku[sq.skuCode] ?: 0) + sq.quantity
                if (newTotal > allowed) {
                    throw BusinessException(
                        BusinessException.BOX_QTY_EXCEED,
                        "装箱超过可装量: SKU=${sq.skuCode}, 已装=${packedBySku[sq.skuCode] ?: 0}, 本箱=${sq.quantity}, 可装=$allowed"
                    )
                }
                packedBySku[sq.skuCode] = newTotal
            }
            val box = Box().apply {
                boxCode = request.boxCode
                transferOrderCode = order.transferOrderCode
                items = request.items.map { BoxItem(it.skuCode, it.quantity) }.toMutableList()
            }
            boxService.save(box)
            order.boxes.add(box)
        }

    /** 旧交运路径（#44 迁入履约聚合）：数量回写改走聚合命令 applyDispatched */
    fun dispatch(request: DispatchRequest): DispatchResponse {
        if (request.boxCodes.toSet().size != request.boxCodes.size) {
            throw BusinessException(BusinessException.BOX_CODE_DUPLICATE, "交运箱号重复")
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
        val transfersByCode = linkedMapOf<String, TransferOrder>()
        boxes.forEach { box ->
            val order = transferOrderRepository.findByCode(box.transferOrderCode)
                ?: throw BusinessException(
                    BusinessException.TRANSFER_NOT_FOUND,
                    "箱号所属调拨不存在: ${box.transferOrderCode}"
                )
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

        val aggregated = mutableMapOf<String, Int>()
        boxes.flatMap { it.items }.forEach { bi ->
            aggregated[bi.skuCode] = (aggregated[bi.skuCode] ?: 0) + bi.quantity
        }
        val aggregatedItems = aggregated.map { (sku, qty) -> SkuQty(sku, qty) }

        // ① 部分确认每个调拨的源 OB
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
                request = cc.miaooo.waves.inventory.client.dto.ConfirmPartialRequest(itemsForThisTransfer),
            ).unwrapOrThrow()
        }

        // ② 物流创建多箱货件
        val shipmentCode = "MPS-${System.currentTimeMillis()}"
        val created = logisticsFeignClient.createMultiPackageShipment(
            CreateMultiPackageShipmentRequest(
                shipmentCode = shipmentCode,
                boxes = boxes.map { box ->
                    MultiPackageShipmentBoxDto(
                        boxCode = box.boxCode,
                        transferOrderCode = box.transferOrderCode,
                        items = box.items.map { SkuQty(it.skuCode, it.quantity) },
                    )
                },
                destinationWarehouseCode = toWarehouse,
                channelCode = request.channelCode,
                destinationCountry = request.destinationCountry,
                destinationZone = request.destinationZone,
                weight = request.weight,
                logisticsAttributes = request.logisticsAttributes,
            )
        ).unwrapOrThrow()

        // ②b 目标仓入库单（IB-MPS- 同号契约）
        inventoryFeignClient.createInboundOrder(
            CreateInboundOrderRequest(
                inboundOrderCode = "IB-MPS-${created.shipmentCode}",
                warehouseCode = toWarehouse,
                sourceType = "TRANSFER",
                sourceCode = created.shipmentCode,
                items = aggregatedItems.map { InboundOrderItemDto(it.skuCode, it.quantity) },
            )
        ).unwrapOrThrow()

        // ④ 回填 Box + ⑤ 聚合命令回写数量与状态
        boxes.forEach { boxService.markDispatched(it, created.shipmentCode) }
        transfersByCode.values.forEach { order ->
            val lines = boxes
                .filter { it.transferOrderCode == order.transferOrderCode }
                .flatMap { it.items }
                .fold(mutableMapOf<String, Int>()) { acc, bi ->
                    acc[bi.skuCode] = (acc[bi.skuCode] ?: 0) + bi.quantity
                    acc
                }
                .map { (sku, qty) -> SkuQty(sku, qty) }
            val allDispatched = order.boxes.isNotEmpty() && order.boxes.all { it.status != BoxStatus.CREATED }
            order.applyDispatched(created.shipmentCode, lines, allDispatched)
            val saved = transferOrderRepository.save(order)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
        }

        return DispatchResponse(shipmentCode = created.shipmentCode, trackingNo = created.trackingNo)
    }

    /**
     * ShipmentCompleted 消费链（#44 迁入履约）：箱签收 → 聚合命令 applyDelivered。
     * 全部箱签收 → COMPLETED 并发布 TransferCompleted（经 registerEvent 事务后统一发出）。
     */
    fun applyShipmentDelivered(shipmentCode: String, boxesByOrder: Map<String, List<Box>>) {
        boxesByOrder.forEach { (orderCode, deliveredBoxes) ->
            aggregateLockRegistry.withCodeLock(orderCode) {
                val order = getByCodeEntity(orderCode)
                val lines = deliveredBoxes
                    .flatMap { it.items }
                    .fold(mutableMapOf<String, Int>()) { acc, bi ->
                        acc[bi.skuCode] = (acc[bi.skuCode] ?: 0) + bi.quantity
                        acc
                    }
                    .map { (sku, qty) -> SkuQty(sku, qty) }
                val allDelivered = order.boxes.isNotEmpty() && order.boxes.all { it.status == BoxStatus.DELIVERED }
                if (order.applyDelivered(shipmentCode, lines, allDelivered)) {
                    val saved = transferOrderRepository.save(order)
                    DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
                }
            }
        }
    }

    fun getByCode(code: String): TransferOrderResponse = toResponse(getByCodeEntity(code))

    fun getFlows(code: String): List<TransferFlowResponse> {
        val order = getByCodeEntity(code)
        return order.items.flatMap { item ->
            item.flows.map {
                TransferFlowResponse(item.skuCode, it.kind.name, it.qty, it.sourceRef, it.operatorId, it.createdAt)
            }
        }
    }

    fun list(pageable: Pageable): PageResponse<TransferOrderResponse> =
        transferOrderRepository.findAll(pageable).toResponse(::toResponse)

    // ———— 内部 ————

    private fun runOrderCommand(code: String, command: (TransferOrder) -> Unit): TransferOrderResponse =
        aggregateLockRegistry.withCodeLock(code) {
            val order = getByCodeEntity(code)
            command(order)
            val saved = transferOrderRepository.save(order)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
            toResponse(saved)
        }

    private fun getByCodeEntity(code: String): TransferOrder =
        transferOrderRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TRANSFER_NOT_FOUND, "调拨单不存在: $code")

    private fun toResponse(order: TransferOrder): TransferOrderResponse = TransferOrderResponse(
        id = order.id,
        transferOrderCode = order.transferOrderCode,
        transferPlanCode = order.transferPlanCode,
        fromWarehouseCode = order.fromWarehouseCode,
        toWarehouseCode = order.toWarehouseCode,
        status = order.status,
        fulfillmentCode = order.fulfillmentCode,
        outboundOrderCode = order.outboundOrderCode?.takeIf { it.isNotEmpty() },
        remark = order.remark,
        labels = order.labels.map { it.name },
        items = order.items.map { item ->
            val balance = order.balanceOf(item.skuCode)
            cc.miaooo.waves.transfer.dto.TransferItemResponse(
                skuCode = item.skuCode,
                quantity = balance.qtyOf(QuantityFlowKind.PLANNED),
                dispatchedQuantity = balance.qtyOf(QuantityFlowKind.DISPATCHED),
                deliveredQuantity = balance.qtyOf(QuantityFlowKind.DELIVERED),
                cancelledQuantity = balance.qtyOf(QuantityFlowKind.CANCELLED),
            )
        },
        boxes = order.boxes.map { toBoxResponse(it) },
        confirmedAt = order.confirmedAt,
        completedAt = order.completedAt,
        cancelledAt = order.cancelledAt,
    )

    fun toBoxResponse(b: Box): BoxResponse = BoxResponse(
        id = b.id,
        boxCode = b.boxCode,
        transferOrderCode = b.transferOrderCode,
        status = b.status,
        shipmentCode = b.shipmentCode,
        items = b.items.map { cc.miaooo.waves.transfer.dto.BoxItemResponse(it.skuCode, it.quantity) },
        dispatchedAt = b.dispatchedAt,
        deliveredAt = b.deliveredAt,
    )
}
