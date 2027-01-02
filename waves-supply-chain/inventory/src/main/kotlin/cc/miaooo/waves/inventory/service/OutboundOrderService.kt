package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.InventoryQtyType
import cc.miaooo.waves.common.enum.InventoryTxType
import cc.miaooo.waves.common.enum.CostLedgerEntryType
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
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class OutboundOrderService @Autowired constructor(
    private val warehouseService: WarehouseService,
    private val inventoryService: InventoryService,
    private val goodsFeignClient: GoodsFeignClient,
    private val outboundOrderRepository: OutboundOrderRepository,
    private val aggregateLockRegistry: AggregateLockRegistry,
    private val inventoryCostCommandHandler: InventoryCostCommandHandler? = null,
) {

    private val log = LoggerFactory.getLogger(OutboundOrderService::class.java)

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
            items = request.items.map {
                OutboundOrderItem(it.skuCode, it.quantity).apply {
                    unitCostBase = it.unitCostBase
                    totalCostBase = it.totalCostBase
                    currencyCode = it.currencyCode
                    exchangeRate = it.exchangeRate
                }
            }.toMutableList()
        }

        // SALES_ORDER / TRANSFER 类型：创建即锁定库存。
        // 两段式：先按 SKU 聚合校验全部明细可用余额，再统一锁定；锁定中途失败时
        // 显式逆操作已锁定明细，避免留下无单据挂靠的孤儿锁（单据未 save，无从 cancel）。
        if (request.sourceType == OutboundSourceType.SALES_ORDER ||
            request.sourceType == OutboundSourceType.TRANSFER
        ) {
            requireSufficientBalance(
                order.warehouseCode,
                order.items.groupingBy { it.skuCode }.fold(0) { acc, i -> acc + i.quantity },
                InventoryQtyType.AVAILABLE, BusinessException.INSUFFICIENT_AVAILABLE, "可用库存"
            )
            val locked = mutableListOf<OutboundOrderItem>()
            try {
                order.items.forEach { item ->
                    inventoryService.lock(
                        warehouseCode = order.warehouseCode,
                        skuCode = item.skuCode,
                        quantity = item.quantity,
                        referenceCode = order.outboundOrderCode,
                        referenceType = "OUTBOUND_ORDER"
                    )
                    locked.add(item)
                }
            } catch (e: Exception) {
                locked.reversed().forEach { item ->
                    runCatching {
                        inventoryService.unlock(
                            warehouseCode = order.warehouseCode,
                            skuCode = item.skuCode,
                            quantity = item.quantity,
                            referenceCode = order.outboundOrderCode,
                            referenceType = "OUTBOUND_ORDER"
                        )
                    }.onFailure {
                        log.warn(
                            "锁定回滚失败，需人工核对: WH={}, SKU={}, qty={}, {}",
                            order.warehouseCode, item.skuCode, item.quantity, it.message
                        )
                    }
                }
                throw e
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

    fun list(
        pageable: Pageable,
        statuses: List<OutboundOrderStatus>? = null,
    ): PageResponse<OutboundOrderResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            outboundOrderRepository.findAll(pageable)
        } else {
            outboundOrderRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = OutboundOrderStatus.entries.associate {
            it.name to outboundOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    // 单据级锁（#81）：confirm 全段在出库单编码锁内串行——并发确认同单时，后到者
    // 锁内重读到 CONFIRMED 被 5013 拒绝，杜绝「双过状态检查 → 双扣库存」；
    // 多实例部署由 OutboundOrder @Version 乐观锁承接（9001）。
    fun confirm(code: String): OutboundOrderResponse = aggregateLockRegistry.withCodeLock(code) {
        val order = findByCode(code)
            ?: throw BusinessException(BusinessException.OB_NOT_FOUND, "出库单不存在: $code")

        if (order.status != OutboundOrderStatus.PROCESSING) {
            throw BusinessException(
                BusinessException.OB_STATUS_INVALID,
                "仅PROCESSING状态可确认，当前状态: ${order.status}"
            )
        }

        // 两段式：先按 SKU 聚合校验全部明细余额，再统一扣减；扣减中途失败时把已扣减
        // 明细按原量补回对应桶并重置已确认量——单据留在 PROCESSING 可安全重试，
        // 重试不会对已补回的明细重复扣减。
        when (order.sourceType) {
            OutboundSourceType.SALES_ORDER, OutboundSourceType.TRANSFER -> {
                requireSufficientBalance(
                    order.warehouseCode,
                    order.items.groupingBy { it.skuCode }.fold(0) { acc, i -> acc + i.quantity },
                    InventoryQtyType.LOCKED, BusinessException.INSUFFICIENT_LOCKED, "待发库存"
                )
                val txType = if (order.sourceType == OutboundSourceType.SALES_ORDER) {
                    InventoryTxType.ORDER_OUTBOUND
                } else {
                    InventoryTxType.TRANSFER_OUT
                }
                val confirmed = mutableListOf<OutboundOrderItem>()
                try {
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
                        confirmed.add(item)
                    }
                    order.items.forEachIndexed { idx, item ->
                        if (order.sourceType == OutboundSourceType.SALES_ORDER) {
                            inventoryCostCommandHandler?.recordOutboundCost(
                                warehouseCode = order.warehouseCode,
                                skuCode = item.skuCode,
                                quantity = item.quantity,
                                entryType = CostLedgerEntryType.SALES_OUTBOUND,
                                sourceDocType = "OUTBOUND_ORDER",
                                sourceDocCode = order.outboundOrderCode,
                                idempotencyKey = "OB:${order.outboundOrderCode}:$idx:${item.skuCode}:SALES_OUTBOUND",
                            )
                        } else {
                            inventoryCostCommandHandler?.recordTransferOutCost(
                                fromWarehouseCode = order.warehouseCode,
                                toWarehouseCode = "",
                                transferOrderCode = order.sourceCode,
                                shipmentCode = order.sourceCode.ifBlank { order.outboundOrderCode },
                                outboundOrderCode = order.outboundOrderCode,
                                skuCode = item.skuCode,
                                quantity = item.quantity,
                                idempotencyKey = "OB:${order.outboundOrderCode}:$idx:${item.skuCode}:TRANSFER_OUT",
                            )
                        }
                    }
                } catch (e: Exception) {
                    rollbackConfirmedItems(order, confirmed, InventoryQtyType.LOCKED)
                    throw e
                }
            }
            OutboundSourceType.PURCHASE_RETURN, OutboundSourceType.MANUAL -> {
                requireSufficientBalance(
                    order.warehouseCode,
                    order.items.groupingBy { it.skuCode }.fold(0) { acc, i -> acc + i.quantity },
                    InventoryQtyType.AVAILABLE, BusinessException.INSUFFICIENT_AVAILABLE, "可用库存"
                )
                val txType = if (order.sourceType == OutboundSourceType.PURCHASE_RETURN) {
                    InventoryTxType.PURCHASE_RETURN_OUT
                } else {
                    InventoryTxType.ADJUSTMENT
                }
                val confirmed = mutableListOf<OutboundOrderItem>()
                try {
                    order.items.forEach { item ->
                        inventoryService.outboundFromAvailable(
                            warehouseCode = order.warehouseCode,
                            skuCode = item.skuCode,
                            quantity = item.quantity,
                            txType = txType,
                            referenceCode = order.outboundOrderCode,
                            referenceType = "OUTBOUND_ORDER"
                        )
                        item.confirmedQuantity = item.quantity
                        confirmed.add(item)
                    }
                    order.items.forEachIndexed { idx, item ->
                        if (order.sourceType == OutboundSourceType.PURCHASE_RETURN) {
                            inventoryCostCommandHandler?.recordPurchaseReturnCost(
                                warehouseCode = order.warehouseCode,
                                skuCode = item.skuCode,
                                quantity = item.quantity,
                                sourceDocType = "OUTBOUND_ORDER",
                                sourceDocCode = order.outboundOrderCode,
                                idempotencyKey = "OB:${order.outboundOrderCode}:$idx:${item.skuCode}:PURCHASE_RETURN_OUT",
                                unitCostBase = item.unitCostBase,
                                totalCostBase = item.totalCostBase,
                                currencyCode = item.currencyCode,
                                exchangeRate = item.exchangeRate,
                            )
                        } else {
                            inventoryCostCommandHandler?.recordOutboundCost(
                                warehouseCode = order.warehouseCode,
                                skuCode = item.skuCode,
                                quantity = item.quantity,
                                entryType = CostLedgerEntryType.STOCK_ADJUST_OUT,
                                sourceDocType = "OUTBOUND_ORDER",
                                sourceDocCode = order.outboundOrderCode,
                                idempotencyKey = "OB:${order.outboundOrderCode}:$idx:${item.skuCode}:STOCK_ADJUST_OUT",
                            )
                        }
                    }
                } catch (e: Exception) {
                    rollbackConfirmedItems(order, confirmed, InventoryQtyType.AVAILABLE)
                    throw e
                }
            }
        }

        order.status = OutboundOrderStatus.CONFIRMED
        outboundOrderRepository.save(order)
        toResponse(order)
    }

    /**
     * 部分确认：调拨一单分多箱交运场景，每次交运只确认一部分数量。
     * 全部明细确认完毕后，整单自动转为 CONFIRMED。
     * 与 confirm 同把单据锁串行（#81）：并发分批交运对 confirmedQuantity 的
     * 读-改-写与「超待发量」校验同样存在 check-then-act 竞态。
     */
    fun confirmPartial(
        code: String,
        items: List<cc.miaooo.waves.common.dto.SkuQty>,
        shipmentCode: String? = null,
        destinationWarehouseCode: String? = null,
    ): OutboundOrderResponse =
        aggregateLockRegistry.withCodeLock(code) {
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
            val beforeConfirmed = oi.confirmedQuantity
            oi.confirmedQuantity += sq.quantity
            val effectiveShipmentCode = shipmentCode?.takeIf { it.isNotBlank() }
                ?: order.sourceCode.ifBlank { order.outboundOrderCode }
            inventoryCostCommandHandler?.recordTransferOutCost(
                fromWarehouseCode = order.warehouseCode,
                toWarehouseCode = destinationWarehouseCode.orEmpty(),
                transferOrderCode = order.sourceCode,
                shipmentCode = effectiveShipmentCode,
                outboundOrderCode = order.outboundOrderCode,
                skuCode = sq.skuCode,
                quantity = sq.quantity,
                idempotencyKey = "OB:${order.outboundOrderCode}:PARTIAL:$effectiveShipmentCode:${sq.skuCode}:$beforeConfirmed:${oi.confirmedQuantity}",
            )
        }

        // 全部明细确认完毕 → 整单 CONFIRMED
        if (order.items.all { it.confirmedQuantity == it.quantity }) {
            order.status = OutboundOrderStatus.CONFIRMED
        }
        outboundOrderRepository.save(order)
        toResponse(order)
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

        // SALES_ORDER / TRANSFER 类型：取消时释放已锁定的库存（仅释放尚未确认部分）。
        // 两段式：先校验全部待释放余额，再统一释放；中途失败把已释放明细重新锁回，
        // 保证库存与单据状态一致后可安全重试。
        if (order.sourceType == OutboundSourceType.SALES_ORDER ||
            order.sourceType == OutboundSourceType.TRANSFER
        ) {
            val remainingBySku = order.items.groupingBy { it.skuCode }
                .fold(0) { acc, i -> acc + (i.quantity - i.confirmedQuantity) }
                .filterValues { it > 0 }
            requireSufficientBalance(
                order.warehouseCode, remainingBySku,
                InventoryQtyType.LOCKED, BusinessException.INSUFFICIENT_LOCKED, "待发库存"
            )
            val released = mutableListOf<OutboundOrderItem>()
            try {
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
                        released.add(item)
                    }
                }
            } catch (e: Exception) {
                released.reversed().forEach { item ->
                    runCatching {
                        inventoryService.lock(
                            warehouseCode = order.warehouseCode,
                            skuCode = item.skuCode,
                            quantity = item.quantity - item.confirmedQuantity,
                            referenceCode = order.outboundOrderCode,
                            referenceType = "OUTBOUND_ORDER"
                        )
                    }.onFailure {
                        log.warn(
                            "释放回滚失败，需人工核对: WH={}, SKU={}, {}",
                            order.warehouseCode, item.skuCode, it.message
                        )
                    }
                }
                throw e
            }
        }

        order.status = OutboundOrderStatus.CANCELLED
        outboundOrderRepository.save(order)
        return toResponse(order)
    }

    fun findByCode(code: String): OutboundOrder? {
        return outboundOrderRepository.findByCode(code)
    }

    /** 两段式第一步：按 SKU 聚合需求量后整体校验指定桶余额（同 SKU 多明细也正确）。 */
    private fun requireSufficientBalance(
        warehouseCode: String,
        requiredBySku: Map<String, Int>,
        qtyType: InventoryQtyType,
        errorCode: Int,
        balanceName: String
    ) {
        requiredBySku.forEach { (skuCode, required) ->
            val inv = inventoryService.find(warehouseCode, skuCode)
            val balance = when (qtyType) {
                InventoryQtyType.AVAILABLE -> inv?.availableQty ?: 0
                else -> inv?.lockedQty ?: 0
            }
            if (balance < required) {
                throw BusinessException(
                    errorCode,
                    "${balanceName}不足: WH=$warehouseCode, SKU=$skuCode, 需要=$required, 当前=$balance"
                )
            }
        }
    }

    /** 两段式失败补偿：已扣减明细按原量补回对应桶（locked 扣减补 LOCKED / available 扣减补 AVAILABLE），并重置已确认量。 */
    private fun rollbackConfirmedItems(
        order: OutboundOrder,
        confirmed: List<OutboundOrderItem>,
        qtyType: InventoryQtyType
    ) {
        confirmed.reversed().forEach { item ->
            runCatching {
                inventoryService.adjust(
                    warehouseCode = order.warehouseCode,
                    skuCode = item.skuCode,
                    qtyType = qtyType,
                    delta = item.quantity,
                    referenceCode = order.outboundOrderCode,
                    referenceType = "OUTBOUND_ORDER_ROLLBACK"
                )
            }.onFailure {
                log.warn(
                    "确认回滚失败，需人工核对: WH={}, SKU={}, qty={}, {}",
                    order.warehouseCode, item.skuCode, item.quantity, it.message
                )
            }
            item.confirmedQuantity = 0
        }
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
                    confirmedQuantity = it.confirmedQuantity,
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
