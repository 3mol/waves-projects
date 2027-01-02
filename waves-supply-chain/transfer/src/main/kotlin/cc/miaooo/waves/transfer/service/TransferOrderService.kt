package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.enum.TransferStatus
import cc.miaooo.waves.common.dto.SkuQty
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.transfer.dto.CancelItemsRequest
import cc.miaooo.waves.transfer.dto.CancelTransferRequest
import cc.miaooo.waves.transfer.dto.CreateTransferOrderRequest
import cc.miaooo.waves.transfer.dto.ReplaceItemsRequest
import cc.miaooo.waves.transfer.dto.TransferFlowResponse
import cc.miaooo.waves.transfer.dto.TransferOrderResponse
import cc.miaooo.waves.transfer.dto.TransferOrderStatsResponse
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
 * 调拨单应用服务（#44 目标态）：装箱/交运已迁履约聚合（TransferFulfillmentService），
 * 本服务只承载调拨单聚合生命周期：创建/替换明细/确认/取消两形态/查询。
 * 状态与数量回写全部经履约事件消费器（TransferDomainEventConsumer）驱动。
 */
@Service
@Transactional
class TransferOrderService(
    private val transferOrderRepository: TransferOrderRepository,
    private val transferPlanRepository: TransferPlanRepository,
    private val planQuotaGuard: PlanQuotaGuard,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val inventoryFeignClient: InventoryFeignClient,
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
     * 锁库与不足校验是出库单创建的职责（5004 透传）。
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

    fun getByCode(code: String): TransferOrderResponse = toResponse(getByCodeEntity(code))

    fun getFlows(code: String): List<TransferFlowResponse> {
        val order = getByCodeEntity(code)
        return order.items.flatMap { item ->
            item.flows.map {
                TransferFlowResponse(item.skuCode, it.kind.name, it.qty, it.sourceRef, it.operatorId, it.createdAt)
            }
        }
    }

    fun list(pageable: Pageable, statuses: List<TransferStatus>? = null): PageResponse<TransferOrderResponse> {
        val page = statuses?.takeIf { it.isNotEmpty() }
            ?.let { transferOrderRepository.findByStatusIn(it, pageable) }
            ?: transferOrderRepository.findAll(pageable)
        return page.toResponse(::toResponse)
    }

    /** stats 端点（页面契约四件套之二）：按状态计数 + 域特有指标。 */
    fun stats(): TransferOrderStatsResponse {
        val byStatus = TransferStatus.entries.associate { it.name to transferOrderRepository.countByStatus(it) }
        return TransferOrderStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
            extra = mapOf(
                "pendingFulfillment" to transferOrderRepository.countByStatusAndFulfillmentCodeIsNull(TransferStatus.CONFIRMED),
            ),
        )
    }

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
        boxes = emptyList(), // 箱已迁履约聚合：GET /code/{code}/boxes 经 fulfillmentService 反查
        confirmedAt = order.confirmedAt,
        completedAt = order.completedAt,
        cancelledAt = order.cancelledAt,
        createdAt = order.createdAt,
        updatedAt = order.updatedAt,
    )
}
