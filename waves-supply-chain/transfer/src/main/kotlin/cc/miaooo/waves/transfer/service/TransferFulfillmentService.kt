package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.enum.TransferFulfillmentStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateMultiPackageShipmentRequest
import cc.miaooo.waves.logistics.client.dto.MultiPackageShipmentBoxDto
import cc.miaooo.waves.transfer.dto.AddFulfillmentBoxRequest
import cc.miaooo.waves.transfer.dto.CreateFulfillmentRequest
import cc.miaooo.waves.transfer.dto.DispatchFulfillmentRequest
import cc.miaooo.waves.transfer.dto.DispatchResponse
import cc.miaooo.waves.transfer.dto.FulfillmentResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
import cc.miaooo.waves.transfer.dto.MeasureBoxRequest
import cc.miaooo.waves.transfer.entity.AllocationLine
import cc.miaooo.waves.transfer.entity.BoxMeasurements
import cc.miaooo.waves.transfer.entity.Operator
import cc.miaooo.waves.transfer.entity.OrderSnapshot
import cc.miaooo.waves.transfer.entity.TransferFulfillment
import cc.miaooo.waves.transfer.repository.TransferFulfillmentRepository
import cc.miaooo.waves.transfer.repository.TransferOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

/**
 * 履约合并前置策略（主文档 §7，纯函数）：候选成员单全部 CONFIRMED、未挂接其他履约、目的仓一致 → 可创建履约。
 */
object FulfillmentMergePolicy {

    fun checkCandidate(order: cc.miaooo.waves.transfer.entity.TransferOrder) {
        if (order.status != TransferStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION,
                "成员调拨单不是 CONFIRMED 状态: ${order.transferOrderCode}（${order.status}）"
            )
        }
        if (order.fulfillmentCode != null) {
            throw BusinessException(
                BusinessException.ORDER_ALREADY_IN_FULFILLMENT,
                "调拨单已挂接履约单: ${order.transferOrderCode} → ${order.fulfillmentCode}"
            )
        }
    }
}

/**
 * 调拨履约应用服务（#44）：加载聚合 → 调命令 → Feign ACL 编排 → 保存 → 事务提交后发布事件。
 * 交运 = planDispatch（纯校验+分配）→ Feign（MPS + 入库单）→ completeDispatch（落账）。
 */
@Service
@Transactional
class TransferFulfillmentService(
    private val fulfillmentRepository: TransferFulfillmentRepository,
    private val transferOrderRepository: TransferOrderRepository,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val inventoryFeignClient: InventoryFeignClient,
    private val logisticsFeignClient: LogisticsFeignClient,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(TransferFulfillmentService::class.java)

    fun create(request: CreateFulfillmentRequest): FulfillmentResponse {
        if (fulfillmentRepository.existsByCode(request.fulfillmentCode)) {
            throw BusinessException(
                BusinessException.TRANSFER_FULFILLMENT_CODE_DUPLICATE,
                "履约单编码已存在: ${request.fulfillmentCode}"
            )
        }
        val snapshots = request.memberOrderCodes.map { loadSnapshot(it) }
        // 合并前置（应用层读单校验）：CONFIRMED、未挂接他单（快照入参，C1-3 ②）
        snapshots.forEach { snapshot ->
            val order = transferOrderRepository.findByCode(snapshot.transferOrderCode)!!
            FulfillmentMergePolicy.checkCandidate(order)
        }
        val fulfillment = TransferFulfillment.createFrom(snapshots, request.fulfillmentCode, request.remark, Operator())
        val saved = fulfillmentRepository.save(fulfillment)
        DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
        return toResponse(saved)
    }

    /** 并入成员（交运前）：应用层读单校验合并前置（CONFIRMED、未挂接他单——已挂本单则幂等跳过） */
    fun addMember(code: String, transferOrderCode: String): FulfillmentResponse =
        runFulfillmentCommand(code) { fulfillment ->
            val existing = transferOrderRepository.findByCode(transferOrderCode)
                ?: throw BusinessException(BusinessException.TRANSFER_NOT_FOUND, "调拨单不存在: $transferOrderCode")
            if (existing.fulfillmentCode != null && existing.fulfillmentCode != code) {
                throw BusinessException(
                    BusinessException.ORDER_ALREADY_IN_FULFILLMENT,
                    "调拨单已挂接履约单: $transferOrderCode → ${existing.fulfillmentCode}"
                )
            }
            if (existing.fulfillmentCode == null && existing.status != TransferStatus.CONFIRMED) {
                throw BusinessException(
                    BusinessException.FULFILLMENT_MERGE_POLICY_VIOLATION,
                    "并入成员须为 CONFIRMED 状态: $transferOrderCode（${existing.status}）"
                )
            }
            fulfillment.addMemberOrder(loadSnapshot(transferOrderCode), Operator())
        }

    fun dispatchToWarehouse(code: String): FulfillmentResponse =
        runFulfillmentCommand(code) { it.dispatchToWarehouse(Operator()) }

    fun addBox(code: String, request: AddFulfillmentBoxRequest): FulfillmentResponse =
        runFulfillmentCommand(code) { fulfillment ->
            if (fulfillmentRepository.existsBoxCode(request.boxCode)) {
                throw BusinessException(BusinessException.BOX_CODE_DUPLICATE, "箱号已存在: ${request.boxCode}")
            }
            fulfillment.addBox(
                boxCode = request.boxCode,
                items = request.items,
                packForOrderCode = request.packForOrderCode,
                memberSnapshots = loadMemberSnapshots(fulfillment),
                operator = Operator(),
            )
        }

    fun removeBox(code: String, boxCode: String): FulfillmentResponse =
        runFulfillmentCommand(code) { it.removeBox(boxCode) }

    fun measureBox(code: String, boxCode: String, request: MeasureBoxRequest): FulfillmentResponse =
        runFulfillmentCommand(code) { fulfillment ->
            fulfillment.measureBox(
                boxCode,
                BoxMeasurements(request.weight, request.length, request.width, request.height),
            )
        }

    fun completePacking(code: String): FulfillmentResponse =
        runFulfillmentCommand(code) { it.completePacking(Operator()) }

    fun repack(code: String): FulfillmentResponse =
        runFulfillmentCommand(code) { it.repack() }

    fun cancel(code: String): FulfillmentResponse =
        runFulfillmentCommand(code) {
            it.cancel(cc.miaooo.waves.common.event.TransferFulfillmentCancelCause.MANUAL, Operator())
        }

    /**
     * 交运：planDispatch（校验 + 归集分配，纯内存可重试）→ Feign MPS + 目的仓入库单
     * （IB-MPS- 同号，重复 5008 视为已建复用）→ completeDispatch 落账。
     * 任一 Feign 失败本地不动、可整批重试（远端已建的按同号复用）。
     */
    fun dispatch(code: String, request: DispatchFulfillmentRequest): DispatchResponse =
        aggregateLockRegistry.withCodeLock(code) {
            val fulfillment = loadByCode(code)
            val members = loadMemberSnapshots(fulfillment)
            val allocation: List<AllocationLine> = fulfillment.planDispatch(request.boxCodes, request.channelCode, members)

            val boxes = request.boxCodes.map { fulfillment.findBox(it) }
            val aggregated = boxes.flatMap { it.items }
                .groupBy({ it.skuCode }) { it.quantity }
                .map { (sku, qty) -> SkuQty(sku, qty.sum()) }
            val weight = boxes.mapNotNull { it.measurements?.weight }.takeIf { it.isNotEmpty() }?.reduce(BigDecimal::add)

            val created = logisticsFeignClient.createMultiPackageShipment(
                CreateMultiPackageShipmentRequest(
                    shipmentCode = "MPS-${System.currentTimeMillis()}",
                    boxes = boxes.map { box ->
                        // 箱级单一 transferOrderCode 是既有契约（R9）：混箱传 fulfillmentCode 占位展示，
                        // 行级单号归属由本域 allocations 留档；ShipmentCompleted 消费按 boxCode 定位不受影响
                        MultiPackageShipmentBoxDto(
                            boxCode = box.boxCode,
                            transferOrderCode = box.packForOrderCode ?: fulfillment.fulfillmentCode,
                            items = box.items.map { SkuQty(it.skuCode, it.quantity) },
                        )
                    },
                    destinationWarehouseCode = fulfillment.toWarehouseCode,
                    channelCode = request.channelCode,
                    destinationCountry = request.destinationCountry,
                    destinationZone = request.destinationZone,
                    weight = weight,
                    logisticsAttributes = request.logisticsAttributes,
                )
            ).unwrapOrThrow()

            val inboundOrderCode = "IB-MPS-${created.shipmentCode}"
            runCatching {
                inventoryFeignClient.createInboundOrder(
                    CreateInboundOrderRequest(
                        inboundOrderCode = inboundOrderCode,
                        warehouseCode = fulfillment.toWarehouseCode,
                        sourceType = "TRANSFER",
                        sourceCode = created.shipmentCode,
                        items = aggregated.map { InboundOrderItemDto(it.skuCode, it.quantity) },
                    )
                ).unwrapOrThrow()
            }.onFailure { e ->
                if (e is BusinessException && e.code == BusinessException.IB_CODE_DUPLICATE) {
                    log.info("入库单已建复用: {}", inboundOrderCode)
                } else {
                    throw e
                }
            }

            fulfillment.completeDispatch(created.shipmentCode, inboundOrderCode, request.boxCodes, request.channelCode, allocation, Operator())
            val saved = fulfillmentRepository.save(fulfillment)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
            DispatchResponse(shipmentCode = created.shipmentCode, trackingNo = created.trackingNo)
        }

    /** ShipmentCompleted 消费链：按 boxCode 定位履约 → applyBoxesDelivered（幂等） */
    fun applyShipmentCompleted(boxCodes: List<String>) {
        boxCodes.mapNotNull { fulfillmentRepository.findByBoxCode(it) }
            .distinct()
            .forEach { fulfillment ->
                aggregateLockRegistry.withCodeLock(fulfillment.fulfillmentCode) {
                    val shipments = fulfillment.boxes.filter { it.boxCode in boxCodes }.mapNotNull { it.shipmentCode }.distinct()
                    shipments.forEach { shipmentCode ->
                        val codes = fulfillment.boxes.filter { it.shipmentCode == shipmentCode && it.boxCode in boxCodes }
                            .map { it.boxCode }
                        if (fulfillment.applyBoxesDelivered(shipmentCode, codes)) {
                            val saved = fulfillmentRepository.save(fulfillment)
                            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
                        }
                    }
                }
            }
    }

    /** 成员单反查（挂接对账视图，§10）：实时挂接 vs memberOrderCodes 差异 */
    fun memberOrders(code: String): List<cc.miaooo.waves.transfer.dto.FulfillmentMemberResponse> {
        val fulfillment = loadByCode(code)
        return fulfillment.memberOrderCodes.map { memberCode ->
            val order = transferOrderRepository.findByCode(memberCode)
            cc.miaooo.waves.transfer.dto.FulfillmentMemberResponse(
                transferOrderCode = memberCode,
                status = order?.status?.name,
                fulfillmentCode = order?.fulfillmentCode,
                joined = order?.fulfillmentCode == code,
            )
        }
    }

    fun getByCode(code: String): FulfillmentResponse = toResponse(loadByCode(code))

    fun getBox(boxCode: String): cc.miaooo.waves.transfer.dto.BoxResponse {
        val fulfillment = fulfillmentRepository.findByBoxCode(boxCode)
            ?: throw BusinessException(BusinessException.BOX_NOT_FOUND, "箱子不存在: $boxCode")
        val box = fulfillment.findBox(boxCode)
        return toBoxResponse(box)
    }

    fun list(
        pageable: Pageable,
        statuses: List<TransferFulfillmentStatus>? = null,
    ): PageResponse<FulfillmentResponse> {
        val page = statuses?.takeIf { it.isNotEmpty() }
            ?.let { fulfillmentRepository.findByStatusIn(it, pageable) }
            ?: fulfillmentRepository.findAll(pageable)
        return page.toResponse(::toResponse)
    }

    /** stats 端点（页面契约四件套之二）。 */
    fun stats(): TransferOrderStatsResponse {
        val byStatus = TransferFulfillmentStatus.entries.associate { it.name to fulfillmentRepository.countByStatus(it) }
        return TransferOrderStatsResponse(total = byStatus.values.sum(), byStatus = byStatus)
    }

    // ———— 内部 ————

    private fun runFulfillmentCommand(code: String, command: (TransferFulfillment) -> Unit): FulfillmentResponse =
        aggregateLockRegistry.withCodeLock(code) {
            val fulfillment = loadByCode(code)
            command(fulfillment)
            val saved = fulfillmentRepository.save(fulfillment)
            DomainEventPublisherSupport.publishDomainEvents(saved, eventPublisher)
            toResponse(saved)
        }

    private fun loadByCode(code: String): TransferFulfillment =
        fulfillmentRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TRANSFER_FULFILLMENT_NOT_FOUND, "履约单不存在: $code")

    /** 只读加载成员单快照（C1-3 ②：命令入参，聚合不跨聚合查询） */
    private fun loadMemberSnapshots(fulfillment: TransferFulfillment): List<OrderSnapshot> =
        fulfillment.memberOrderCodes.mapNotNull { code ->
            transferOrderRepository.findByCode(code)?.let { toSnapshot(it) }
        }

    private fun loadSnapshot(code: String): OrderSnapshot {
        val order = transferOrderRepository.findByCode(code)
            ?: throw BusinessException(BusinessException.TRANSFER_NOT_FOUND, "调拨单不存在: $code")
        return toSnapshot(order)
    }

    private fun toSnapshot(order: cc.miaooo.waves.transfer.entity.TransferOrder): OrderSnapshot =
        OrderSnapshot(
            transferOrderCode = order.transferOrderCode,
            toWarehouseCode = order.toWarehouseCode,
            items = order.items.map { item ->
                val balance = order.balanceOf(item.skuCode)
                OrderSnapshot.ItemSnapshot(
                    skuCode = item.skuCode,
                    plannedQty = balance.qtyOf(cc.miaooo.waves.transfer.entity.QuantityFlowKind.PLANNED),
                    cancelledQty = balance.qtyOf(cc.miaooo.waves.transfer.entity.QuantityFlowKind.CANCELLED),
                )
            },
        )

    private fun toResponse(f: TransferFulfillment): FulfillmentResponse = FulfillmentResponse(
        fulfillmentCode = f.fulfillmentCode,
        status = f.status.name,
        toWarehouseCode = f.toWarehouseCode,
        channelCode = f.channelCode,
        memberOrderCodes = f.memberOrderCodes.toList(),
        remark = f.remark,
        boxes = f.boxes.map { toBoxResponse(it) },
        inboundLinks = f.inboundLinks.map {
            cc.miaooo.waves.transfer.dto.InboundLinkResponse(it.shipmentCode, it.inboundOrderCode, it.confirmed)
        },
        allocations = f.allocations.map {
            cc.miaooo.waves.transfer.dto.AllocationResponse(it.shipmentCode, it.transferOrderCode, it.skuCode, it.quantity)
        },
        createdAt = f.createdAt,
        updatedAt = f.updatedAt,
    )

    private fun toBoxResponse(b: cc.miaooo.waves.transfer.entity.Box): cc.miaooo.waves.transfer.dto.BoxResponse =
        cc.miaooo.waves.transfer.dto.BoxResponse(
            id = b.id,
            boxCode = b.boxCode,
            transferOrderCode = b.packForOrderCode ?: "",
            status = b.status,
            shipmentCode = b.shipmentCode,
            inboundOrderCode = b.inboundOrderCode,
            items = b.items.map { cc.miaooo.waves.transfer.dto.BoxItemResponse(it.skuCode, it.quantity) },
            weight = b.measurements?.weight,
            dispatchedAt = b.dispatchedAt,
            deliveredAt = b.deliveredAt,
        )
}
