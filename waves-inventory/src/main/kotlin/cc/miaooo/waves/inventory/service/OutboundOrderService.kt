package cc.miaooo.waves.inventory.service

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
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class OutboundOrderService(
    private val warehouseService: WarehouseService,
    private val inventoryService: InventoryService,
    private val goodsFeignClient: GoodsFeignClient
) {

    private val outboundOrderMap = ConcurrentHashMap<Long, OutboundOrder>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreateOutboundOrderRequest): OutboundOrderResponse {
        if (outboundOrderMap.values.any { it.outboundOrderCode == request.outboundOrderCode }) {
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
            id = idGenerator.getAndIncrement()
            outboundOrderCode = request.outboundOrderCode
            warehouseCode = request.warehouseCode
            sourceType = request.sourceType
            sourceCode = request.sourceCode
            status = OutboundOrderStatus.PROCESSING
            items = request.items.map { OutboundOrderItem(it.skuCode, it.quantity) }.toMutableList()
        }

        // SALES_ORDER 类型：创建即锁定库存
        if (request.sourceType == OutboundSourceType.SALES_ORDER) {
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

        outboundOrderMap[order.id!!] = order
        return toResponse(order)
    }

    fun getByCode(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")
        return toResponse(order)
    }

    fun list(): List<OutboundOrderResponse> {
        return outboundOrderMap.values.map { toResponse(it) }
    }

    fun confirm(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.INVALID_ORDER_STATUS,
                "仅PROCESSING状态可确认，当前状态: ${order.status}"
            )
        }

        when (order.sourceType) {
            OutboundSourceType.SALES_ORDER -> {
                order.items.forEach { item ->
                    inventoryService.outboundFromLocked(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        txType = InventoryTxType.ORDER_OUTBOUND,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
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
                }
            }
            OutboundSourceType.TRANSFER -> {
                order.items.forEach { item ->
                    inventoryService.outboundFromAvailable(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        txType = InventoryTxType.TRANSFER_OUT,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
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
                }
            }
        }

        order.status = OutboundOrderStatus.CONFIRMED
        return toResponse(order)
    }

    fun cancel(code: String): OutboundOrderResponse {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.INVALID_ORDER_STATUS,
                "仅PROCESSING状态可取消，当前状态: ${order.status}"
            )
        }

        // SALES_ORDER 类型：取消时释放已锁定的库存
        if (order.sourceType == OutboundSourceType.SALES_ORDER) {
            order.items.forEach { item ->
                inventoryService.unlock(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    referenceCode = order.outboundOrderCode,
                    referenceType = "OUTBOUND_ORDER"
                )
            }
        }

        order.status = OutboundOrderStatus.CANCELLED
        return toResponse(order)
    }

    fun findByCode(code: String): OutboundOrder? {
        return outboundOrderMap.values.find { it.outboundOrderCode == code }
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
                    quantity = it.quantity
                )
            }
        )
    }
}
