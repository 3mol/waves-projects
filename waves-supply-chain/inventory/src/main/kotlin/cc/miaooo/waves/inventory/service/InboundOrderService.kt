package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import cc.miaooo.waves.common.enum.InboundOrderStatus
import cc.miaooo.waves.common.enum.InboundSourceType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.event.ShipmentCompletedPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.dto.InboundOrderItemResponse
import cc.miaooo.waves.inventory.dto.InboundOrderResponse
import cc.miaooo.waves.inventory.entity.InboundOrder
import cc.miaooo.waves.inventory.entity.InboundOrderItem
import cc.miaooo.waves.inventory.repository.InboundOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class InboundOrderService @Autowired constructor(
    private val warehouseService: WarehouseService,
    private val inventoryService: InventoryService,
    private val goodsFeignClient: GoodsFeignClient,
    private val inboundOrderRepository: InboundOrderRepository,
    private val inventoryCostCommandHandler: InventoryCostCommandHandler? = null,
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
            items = request.items.map {
                InboundOrderItem(it.skuCode, it.quantity).apply {
                    unitCostBase = it.unitCostBase
                    totalCostBase = it.totalCostBase
                    currencyCode = it.currencyCode
                    exchangeRate = it.exchangeRate
                }
            }.toMutableList()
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

        order.items.forEachIndexed { idx, item ->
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
                val entryType = when (order.sourceType) {
                    InboundSourceType.PURCHASE_RECEIVE -> CostLedgerEntryType.PURCHASE_INBOUND
                    InboundSourceType.RETURN_RECEIVE -> CostLedgerEntryType.RETURN_INBOUND
                    else -> CostLedgerEntryType.STOCK_ADJUST_IN
                }
                inventoryCostCommandHandler?.recordInboundCost(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    quantity = item.quantity,
                    entryType = entryType,
                    sourceDocType = "INBOUND_ORDER",
                    sourceDocCode = order.inboundOrderCode,
                    idempotencyKey = "IB:${order.inboundOrderCode}:$idx:${item.skuCode}:${entryType.name}",
                    unitCostBase = item.unitCostBase,
                    totalCostBase = item.totalCostBase,
                    currencyCode = item.currencyCode,
                    exchangeRate = item.exchangeRate,
                )
            }
        }
        if (order.sourceType == InboundSourceType.TRANSFER) {
            inventoryCostCommandHandler?.capitalizeTransferShipment(
                inboundOrderCode = order.inboundOrderCode,
                destinationWarehouseCode = order.warehouseCode,
                shipmentCode = order.sourceCode.ifBlank { order.inboundOrderCode },
                items = order.items.map { it.skuCode to it.quantity },
                fromShipmentEvent = false,
            )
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

    /**
     * 消费 `ShipmentCompleted` 专用幂等确认：
     * 先校验并资本化调拨在途货物成本 + 头程运费（若在途记录尚未到达则抛 5051 交由 Kafka 重试），
     * 再将对应入库单状态转为 CONFIRMED。
     */
    fun confirmTransferShipmentIfProcessing(
        inboundOrderCode: String,
        payload: ShipmentCompletedPayload,
    ): InboundOrderResponse {
        val order = findByCode(inboundOrderCode)
            ?: throw BusinessException(BusinessException.IB_NOT_FOUND, "入库单不存在: $inboundOrderCode")
        if (order.status == InboundOrderStatus.CONFIRMED) {
            log.info("调拨入库单已确认，幂等跳过重复货件完成事件: inboundOrderCode={}", inboundOrderCode)
            return toResponse(order)
        }
        if (order.status != InboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.IB_STATUS_INVALID,
                "仅PROCESSING状态可确认，当前状态: ${order.status}"
            )
        }
        // 前置校验所有明细在途库存充足（先验后改，避免中途失败导致半变更）
        val requiredBySku = order.items.groupingBy { it.skuCode }.fold(0) { acc, i -> acc + i.quantity }
        requiredBySku.forEach { (skuCode, required) ->
            val currentInTransit = inventoryService.find(order.warehouseCode, skuCode)?.inTransitQty ?: 0
            if (currentInTransit < required) {
                throw BusinessException(
                    BusinessException.INSUFFICIENT_IN_TRANSIT,
                    "在途库存不足: WH=${order.warehouseCode}, SKU=$skuCode, 需要=$required, 当前=$currentInTransit"
                )
            }
        }
        // 前置校验调拨在途成本记录已到达（in-memory 与 db 均在变更物理库存前快速失败抛出 5051 供重试）
        val boxSkuCodes = payload.boxes
            .flatMap { it.items }
            .filter { it.quantity > 0 }
            .map { it.skuCode }
            .distinct()
        if (boxSkuCodes.isNotEmpty()) {
            inventoryCostCommandHandler?.verifyTransitRecordsPresent(payload.shipmentCode, boxSkuCodes)
        }
        order.items.forEach { item ->
            inventoryService.inboundFromInTransit(
                warehouseCode = order.warehouseCode,
                skuCode = item.skuCode,
                quantity = item.quantity,
                referenceCode = order.inboundOrderCode,
                referenceType = "INBOUND_ORDER"
            )
        }
        if (boxSkuCodes.isNotEmpty()) {
            inventoryCostCommandHandler?.capitalizeFromShipmentPayload(inboundOrderCode, payload)
        }
        order.status = InboundOrderStatus.CONFIRMED
        inboundOrderRepository.save(order)
        return toResponse(order)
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
                    quantity = it.quantity,
                    unitCostBase = it.unitCostBase,
                    totalCostBase = it.totalCostBase,
                    currencyCode = it.currencyCode,
                    exchangeRate = it.exchangeRate,
                )
            },
            createdAt = order.createdAt,
            updatedAt = order.updatedAt,
        )
    }
}
