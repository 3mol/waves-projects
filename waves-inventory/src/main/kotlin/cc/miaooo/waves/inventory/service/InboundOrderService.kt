package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.InboundOrderItemResponse
import cc.miaooo.waves.inventory.dto.InboundOrderResponse
import cc.miaooo.waves.inventory.entity.InboundOrder
import cc.miaooo.waves.inventory.entity.InboundOrderItem
import cc.miaooo.waves.inventory.repository.InboundOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class InboundOrderService(
    private val warehouseService: WarehouseService,
    private val inventoryService: InventoryService,
    private val goodsFeignClient: GoodsFeignClient,
    private val inboundOrderRepository: InboundOrderRepository
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun create(request: CreateInboundOrderRequest): InboundOrderResponse {
        if (inboundOrderRepository.existsByCode(request.inboundOrderCode)) {
            throw BusinessException(
                BusinessException.IB_CODE_DUPLICATE,
                "入库单编码已存在: ${request.inboundOrderCode}"
            )
        }
        if (warehouseService.findByCode(request.warehouseCode) == null) {
            throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: ${request.warehouseCode}"
            )
        }
        validateSkuCodes(request.items.map { it.skuCode }.toSet())

        val order = InboundOrder().apply {
            inboundOrderCode = request.inboundOrderCode
            warehouseCode = request.warehouseCode
            sourceType = request.sourceType
            sourceCode = request.sourceCode
            status = InboundOrderStatus.PROCESSING
            items = request.items.map { InboundOrderItem(it.skuCode, it.quantity) }.toMutableList()
        }

        // TRANSFER 类型：创建即在目标仓库记录在途库存（货还在路上）
        if (request.sourceType == InboundSourceType.TRANSFER) {
            order.items.forEach { item ->
                inventoryService.inTransit(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    referenceCode = order.inboundOrderCode,
                    referenceType = "INBOUND_ORDER"
                )
            }
        }

        inboundOrderRepository.save(order)
        return toResponse(order)
    }

    fun getByCode(code: String): InboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.IB_NOT_FOUND, "入库单不存在: $code")
        return toResponse(order)
    }

    fun list(
        pageable: Pageable,
        statuses: List<InboundOrderStatus>? = null,
    ): PageResponse<InboundOrderResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            inboundOrderRepository.findAll(pageable)
        } else {
            inboundOrderRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = InboundOrderStatus.entries.associate {
            it.name to inboundOrderRepository.countByStatus(it)
        }
        val total = byStatus.values.sum()
        val manual = inboundOrderRepository.countBySourceType(InboundSourceType.MANUAL)
        return StatusStatsResponse(
            total = total,
            byStatus = byStatus,
            extra = mapOf("manual" to manual),
        )
    }

    fun confirm(code: String): InboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.IB_NOT_FOUND, "入库单不存在: $code")

        if (order.status != InboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.IB_STATUS_INVALID,
                "仅PROCESSING状态可确认，当前状态: ${order.status}"
            )
        }

        val txType = when (order.sourceType) {
            InboundSourceType.PURCHASE_RECEIVE -> InventoryTxType.PURCHASE_INBOUND
            InboundSourceType.RETURN_RECEIVE -> InventoryTxType.RETURN_INBOUND
            InboundSourceType.TRANSFER -> InventoryTxType.TRANSFER_IN
            InboundSourceType.MANUAL -> InventoryTxType.ADJUSTMENT
        }

        order.items.forEach { item ->
            if (order.sourceType == InboundSourceType.TRANSFER) {
                // TRANSFER 类型：从在途库存转为可用（货物到达目标仓库）
                inventoryService.inboundFromInTransit(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    referenceCode = order.inboundOrderCode,
                    referenceType = "INBOUND_ORDER"
                )
            } else {
                inventoryService.inbound(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    txType = txType,
                    referenceCode = order.inboundOrderCode,
                    referenceType = "INBOUND_ORDER"
                )
            }
        }

        order.status = InboundOrderStatus.CONFIRMED
        inboundOrderRepository.save(order)
        return toResponse(order)
    }

    /**
     * 消费端幂等确认：若入库单已 CONFIRMED 则直接跳过，避免重复投递或 DLT 重放误触发 5012 异常。
     */
    fun confirmIfProcessing(code: String): InboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.IB_NOT_FOUND, "入库单不存在: $code")
        if (order.status == InboundOrderStatus.CONFIRMED) {
            log.info("入库单已确认，幂等跳过重复事件: inboundOrderCode={}", code)
            return toResponse(order)
        }
        return confirm(code)
    }

    fun findByCode(code: String): InboundOrder? {
        return inboundOrderRepository.findByCode(code)
    }

    private fun validateSkuCodes(skuCodes: Set<String>) {
        if (skuCodes.isEmpty()) return
        // unwrapOrThrow 透传上游业务错误码（如 goods 的 GOODS_UNAVAILABLE），
        // 避免上游失败被空列表兜底吞掉后误报本地 GOODS_NOT_FOUND
        val data = goodsFeignClient.listSkus().unwrapOrThrow()
        val existing = data.map { it.skuCode }.toSet()
        val missing = skuCodes - existing
        if (missing.isNotEmpty()) {
            throw BusinessException(
                BusinessException.GOODS_NOT_FOUND,
                "SKU不存在: ${missing.joinToString(", ")}"
            )
        }
    }

    private fun toResponse(order: InboundOrder): InboundOrderResponse {
        return InboundOrderResponse(
            id = order.id,
            inboundOrderCode = order.inboundOrderCode,
            warehouseCode = order.warehouseCode,
            sourceType = order.sourceType,
            sourceCode = order.sourceCode,
            status = order.status,
            items = order.items.map {
                InboundOrderItemResponse(
                    skuCode = it.skuCode,
                    quantity = it.quantity
                )
            }
        )
    }
}
