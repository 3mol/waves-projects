package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.OutboundSourceType
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.dto.OutboundOrderItemResponse
import cc.miaooo.waves.inventory.dto.OutboundOrderResponse
import cc.miaooo.waves.inventory.entity.OutboundOrder
import cc.miaooo.waves.inventory.entity.OutboundOrderItem
import cc.miaooo.waves.inventory.repository.OutboundOrderRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class OutboundOrderService(
    private val warehouseService: WarehouseService,
    private val inventoryService: InventoryService,
    private val goodsFeignClient: GoodsFeignClient,
    private val outboundOrderRepository: OutboundOrderRepository
) {

    fun create(request: CreateOutboundOrderRequest): OutboundOrderResponse {
        if (outboundOrderRepository.existsByCode(request.outboundOrderCode)) {
            throw BusinessException(
                BusinessException.OB_CODE_DUPLICATE,
                "出库单编码已存在: ${request.outboundOrderCode}"
            )
        }
        if (warehouseService.findByCode(request.warehouseCode) == null) {
            throw BusinessException(
                BusinessException.WAREHOUSE_NOT_FOUND,
                "仓库不存在: ${request.warehouseCode}"
            )
        }
        validateSkuCodes(request.items.map { it.skuCode }.toSet())

        val order = OutboundOrder().apply {
            outboundOrderCode = request.outboundOrderCode
            warehouseCode = request.warehouseCode
            sourceType = request.sourceType
            sourceCode = request.sourceCode
            status = OutboundOrderStatus.PROCESSING
            items = request.items.map { OutboundOrderItem(it.skuCode, it.quantity) }.toMutableList()
        }

        // SALES_ORDER / TRANSFER 类型：创建即锁定库存
        if (request.sourceType == OutboundSourceType.SALES_ORDER ||
            request.sourceType == OutboundSourceType.TRANSFER
        ) {
            order.items.forEach { item ->
                inventoryService.lock(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    referenceCode = order.outboundOrderCode,
                    referenceType = "OUTBOUND_ORDER"
                )
            }
        }

        outboundOrderRepository.save(order)
        return toResponse(order)
    }

    fun getByCode(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")
        return toResponse(order)
    }

    fun list(pageable: Pageable): PageResponse<OutboundOrderResponse> =
        outboundOrderRepository.findAll(pageable).toResponse(::toResponse)

    fun confirm(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.OB_STATUS_INVALID,
                "仅PROCESSING状态可确认，当前状态: ${order.status}"
            )
        }

        when (order.sourceType) {
            OutboundSourceType.SALES_ORDER, OutboundSourceType.TRANSFER -> {
                val txType = if (order.sourceType == OutboundSourceType.SALES_ORDER) {
                    InventoryTxType.ORDER_OUTBOUND
                } else {
                    InventoryTxType.TRANSFER_OUT
                }
                order.items.forEach { item ->
                    inventoryService.outboundFromLocked(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        txType = txType,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
                    item.confirmedQuantity = item.quantity
                }
            }
            OutboundSourceType.PURCHASE_RETURN -> {
                order.items.forEach { item ->
                    inventoryService.outboundFromAvailable(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        txType = InventoryTxType.TRANSFER_OUT,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
                    item.confirmedQuantity = item.quantity
                }
            }
            OutboundSourceType.MANUAL -> {
                order.items.forEach { item ->
                    inventoryService.outboundFromAvailable(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        txType = InventoryTxType.ADJUSTMENT,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
                    item.confirmedQuantity = item.quantity
                }
            }
        }

        order.status = OutboundOrderStatus.CONFIRMED
        outboundOrderRepository.save(order)
        return toResponse(order)
    }

    /**
     * 部分确认：调拨一单分多箱交运场景，每次交运只确认一部分数量。
     * 全部明细确认完毕后，整单自动转为 CONFIRMED。
     */
    fun confirmPartial(code: String, items: List<cc.miaooo.waves.common.dto.SkuQty>): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.OB_STATUS_INVALID,
                "仅PROCESSING状态可部分确认，当前状态: ${order.status}"
            )
        }
        if (order.sourceType != OutboundSourceType.TRANSFER) {
            throw BusinessException(
                BusinessException.OB_STATUS_INVALID,
                "部分确认仅支持 TRANSFER 类型，当前类型: ${order.sourceType}"
            )
        }
        if (items.isEmpty()) {
            throw BusinessException(BusinessException.OB_STATUS_INVALID, "部分确认明细不能为空")
        }

        items.forEach { sq ->
            val oi = order.items.firstOrNull { it.skuCode == sq.skuCode }
                ?: throw BusinessException(
                    BusinessException.OB_STATUS_INVALID,
                    "SKU 不在出库单内: ${sq.skuCode}"
                )
            if (oi.confirmedQuantity + sq.quantity > oi.quantity) {
                throw BusinessException(
                    BusinessException.OB_STATUS_INVALID,
                    "部分确认超过待发量: SKU=${sq.skuCode}, 已确认=${oi.confirmedQuantity}, 本批=${sq.quantity}, 总量=${oi.quantity}"
                )
            }
            inventoryService.outboundFromLocked(
                warehouseCode = order.warehouseCode,
                skuCode = sq.skuCode,
                quantity = sq.quantity,
                txType = InventoryTxType.TRANSFER_OUT,
                referenceCode = order.outboundOrderCode,
                referenceType = "OUTBOUND_ORDER"
            )
            oi.confirmedQuantity += sq.quantity
        }

        // 全部明细确认完毕 → 整单 CONFIRMED
        if (order.items.all { it.confirmedQuantity == it.quantity }) {
            order.status = OutboundOrderStatus.CONFIRMED
        }
        outboundOrderRepository.save(order)
        return toResponse(order)
    }

    fun cancel(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.OB_STATUS_INVALID,
                "仅PROCESSING状态可取消，当前状态: ${order.status}"
            )
        }

        // SALES_ORDER / TRANSFER 类型：取消时释放已锁定的库存（仅释放尚未确认部分）
        if (order.sourceType == OutboundSourceType.SALES_ORDER ||
            order.sourceType == OutboundSourceType.TRANSFER
        ) {
            order.items.forEach { item ->
                val lockedRemaining = item.quantity - item.confirmedQuantity
                if (lockedRemaining > 0) {
                    inventoryService.unlock(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = lockedRemaining,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
                }
            }
        }

        order.status = OutboundOrderStatus.CANCELLED
        outboundOrderRepository.save(order)
        return toResponse(order)
    }

    fun findByCode(code: String): OutboundOrder? {
        return outboundOrderRepository.findByCode(code)
    }

    private fun validateSkuCodes(skuCodes: Set<String>) {
        if (skuCodes.isEmpty()) return
        val response = goodsFeignClient.listSkus()
        val data = response.data ?: emptyList()
        val existing = data.map { it.skuCode }.toSet()
        val missing = skuCodes - existing
        if (missing.isNotEmpty()) {
            throw BusinessException(
                BusinessException.GOODS_NOT_FOUND,
                "SKU不存在: ${missing.joinToString(", ")}"
            )
        }
    }

    private fun toResponse(order: OutboundOrder): OutboundOrderResponse {
        return OutboundOrderResponse(
            id = order.id,
            outboundOrderCode = order.outboundOrderCode,
            warehouseCode = order.warehouseCode,
            sourceType = order.sourceType,
            sourceCode = order.sourceCode,
            status = order.status,
            items = order.items.map {
                OutboundOrderItemResponse(
                    skuCode = it.skuCode,
                    quantity = it.quantity,
                    confirmedQuantity = it.confirmedQuantity
                )
            }
        )
    }
}
