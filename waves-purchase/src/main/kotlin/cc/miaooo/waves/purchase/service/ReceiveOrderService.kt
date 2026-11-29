package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PurchaseInboundSettlementRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateInboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.InboundOrderItemDto
import cc.miaooo.waves.purchase.dto.CreateReceiveOrderRequest
import cc.miaooo.waves.purchase.dto.ReceiveOrderItemResponse
import cc.miaooo.waves.purchase.dto.ReceiveOrderResponse
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class ReceiveOrderService(
    private val receiveOrderRepository: ReceiveOrderRepository,
    private val purchaseOrderService: PurchaseOrderService,
    private val supplierService: SupplierService,
    private val inventoryFeignClient: InventoryFeignClient,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(ReceiveOrderService::class.java)

    fun create(request: CreateReceiveOrderRequest): ReceiveOrderResponse {
        if (receiveOrderRepository.existsByCode(request.receiveOrderCode)) {
            throw BusinessException(
                BusinessException.RO_CODE_DUPLICATE,
                "收货单编码已存在: ${request.receiveOrderCode}"
            )
        }

        if (supplierService.findByCode(request.supplierCode) == null) {
            throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: ${request.supplierCode}"
            )
        }

        if (!warehouseExists(request.warehouseCode)) {
            throw BusinessException(
                BusinessException.RO_WAREHOUSE_NOT_FOUND,
                "仓库不存在: ${request.warehouseCode}"
            )
        }

        request.items.forEach { validateReceiveItem(it.purchaseOrderCode, it.skuCode, it.quantity) }

        val ro = ReceiveOrder().apply {
            receiveOrderCode = request.receiveOrderCode
            supplierCode = request.supplierCode
            warehouseCode = request.warehouseCode
            status = ReceiveOrderStatus.DRAFT
            items = request.items.map {
                ReceiveOrderItem(it.purchaseOrderCode, it.skuCode, it.quantity)
            }.toMutableList()
        }
        receiveOrderRepository.save(ro)
        return toResponse(ro)
    }

    fun getByCode(code: String): ReceiveOrderResponse {
        val ro = findByCode(code)
            ?: throw BusinessException(BusinessException.RO_NOT_FOUND, "收货单不存在: $code")
        return toResponse(ro)
    }

    fun list(
        pageable: Pageable,
        statuses: List<ReceiveOrderStatus>? = null,
    ): PageResponse<ReceiveOrderResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            receiveOrderRepository.findAll(pageable)
        } else {
            receiveOrderRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = ReceiveOrderStatus.entries.associate {
            it.name to receiveOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    // 防超收确认锁：confirm 的「重跑校验 → 库存联动 → 累加已收 → 置 CONFIRMED」必须整体串行，
    // 否则两张收货单并发确认时会同时通过校验造成累计超收（check-then-act 竞态，#74 并发单测压出）。
    // in-memory 进程内防线；多实例部署由 PO/RO 的 @Version 乐观锁承接（9001 可重试，#81）。
    private val confirmLock = Any()

    fun confirm(code: String): ReceiveOrderResponse = synchronized(confirmLock) {
        val ro = findByCode(code)
            ?: throw BusinessException(BusinessException.RO_NOT_FOUND, "收货单不存在: $code")

        if (ro.status != ReceiveOrderStatus.DRAFT) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅DRAFT状态可确认，当前状态: ${ro.status}"
            )
        }

        // 1. 确认前重跑收货数量校验：多张收货单在 create 时各自通过校验、依次确认后会累计超收，
        //    必须以 confirm 时点的剩余待收量为准；也让「失败后重试」在 receivedQuantity 未变的基础上
        //    重新校验，不会重复累加
        ro.items.forEach { validateReceiveItem(it.purchaseOrderCode, it.skuCode, it.quantity) }

        // 2. 调用库存模块：创建并确认入库单。失败则直接抛出——下面的采购单变更尚未发生，
        //    不会留下「PO 显示已收货、库存从未入库」的幻影收货
        createAndConfirmInboundOrder(ro)

        // 3. 入库成功后，更新对应采购单项的已收货量，并推进采购单状态
        val poStatusUpdates = mutableMapOf<String, PurchaseOrderStatus>()
        ro.items.forEach { item ->
            val po = purchaseOrderService.findByCode(item.purchaseOrderCode)
                ?: throw BusinessException(
                    BusinessException.PO_NOT_FOUND,
                    "采购单不存在: ${item.purchaseOrderCode}"
                )
            val poItem = po.items.find { it.skuCode == item.skuCode }
                ?: throw BusinessException(
                    BusinessException.PO_NOT_FOUND,
                    "采购单项不存在: PO=${item.purchaseOrderCode}, SKU=${item.skuCode}"
                )
            poItem.receivedQuantity += item.quantity
            poStatusUpdates[item.purchaseOrderCode] = computePoStatus(po)
        }
        poStatusUpdates.forEach { (poCode, status) ->
            val po = purchaseOrderService.findByCode(poCode)!!
            po.status = status
        }
        // 显式落盘 PO 推进（#81）：触发 @Version 乐观锁检查，多实例并发 confirm 同一 PO 时
        // 后提交者版本冲突 → 9001；in-memory 下为同引用保存，行为不变
        poStatusUpdates.keys.forEach { poCode ->
            purchaseOrderService.save(purchaseOrderService.findByCode(poCode)!!)
        }

        // 4. 调用结算模块：生成应付明细
        generateSettlementItem(ro)

        ro.status = ReceiveOrderStatus.CONFIRMED
        receiveOrderRepository.save(ro)
        toResponse(ro)
    }

    fun findByCode(code: String): ReceiveOrder? {
        return receiveOrderRepository.findByCode(code)
    }

    private fun computePoStatus(po: cc.miaooo.waves.purchase.entity.PurchaseOrder): PurchaseOrderStatus {
        val allFullyReceived = po.items.all { it.receivedQuantity >= it.quantity }
        val anyReceived = po.items.any { it.receivedQuantity > 0 }
        return when {
            allFullyReceived -> PurchaseOrderStatus.FULLY_RECEIVED
            anyReceived -> PurchaseOrderStatus.PARTIAL_RECEIVED
            else -> po.status
        }
    }

    private fun validateReceiveItem(purchaseOrderCode: String, skuCode: String, quantity: Int) {
        val po = purchaseOrderService.findByCode(purchaseOrderCode)
            ?: throw BusinessException(
                BusinessException.PO_NOT_FOUND,
                "采购单不存在: $purchaseOrderCode"
            )
        if (po.status != PurchaseOrderStatus.SHIPPED &&
            po.status != PurchaseOrderStatus.PARTIAL_RECEIVED
        ) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅SHIPPED/PARTIAL_RECEIVED状态可收货，当前状态: ${po.status}"
            )
        }
        val poItem = po.items.find { it.skuCode == skuCode }
            ?: throw BusinessException(
                BusinessException.PO_NOT_FOUND,
                "采购单项不存在: PO=$purchaseOrderCode, SKU=$skuCode"
            )
        val remaining = poItem.quantity - poItem.receivedQuantity
        if (quantity > remaining) {
            throw BusinessException(
                BusinessException.RECEIVE_QTY_EXCEED,
                "收货数量超过待收量: PO=$purchaseOrderCode, SKU=$skuCode, 待收=$remaining, 本次=$quantity"
            )
        }
    }

    private fun warehouseExists(warehouseCode: String): Boolean {
        return try {
            val response = inventoryFeignClient.getWarehouseByCode(warehouseCode)
            response.code == 200
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.RO_WAREHOUSE_NOT_FOUND,
                "调用 inventory 服务校验仓库失败: ${e.message}"
            )
        }
    }

    private fun createAndConfirmInboundOrder(ro: ReceiveOrder) {
        // 按 SKU 聚合本次入库数量
        val aggregated = ro.items.groupBy { it.skuCode }
            .map { (skuCode, items) ->
                InboundOrderItemDto(skuCode, items.sumOf { it.quantity })
            }

        val request = CreateInboundOrderRequest(
            inboundOrderCode = "IB-${ro.receiveOrderCode}",
            warehouseCode = ro.warehouseCode,
            sourceType = "PURCHASE_RECEIVE",
            sourceCode = ro.receiveOrderCode,
            items = aggregated
        )

        try {
            val createResp = inventoryFeignClient.createInboundOrder(request)
            if (createResp.code != 200) {
                throw BusinessException(
                    BusinessException.RO_INBOUND_FAILED,
                    "创建入库单失败: ${createResp.message}"
                )
            }
            val confirmResp = inventoryFeignClient.confirmInboundOrder(request.inboundOrderCode)
            if (confirmResp.code != 200) {
                throw BusinessException(
                    BusinessException.RO_INBOUND_FAILED,
                    "确认入库单失败: ${confirmResp.message}"
                )
            }
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.RO_INBOUND_FAILED,
                "调用 inventory 服务创建入库单失败: ${e.message}"
            )
        }
    }

    private fun generateSettlementItem(ro: ReceiveOrder) {
        // amount = Σ (quantity × unitPrice) from each linked PO item
        var total = BigDecimal.ZERO
        ro.items.forEach { item ->
            val po = purchaseOrderService.findByCode(item.purchaseOrderCode) ?: return@forEach
            val poItem = po.items.find { it.skuCode == item.skuCode } ?: return@forEach
            total = total.add(poItem.unitPrice.multiply(BigDecimal(item.quantity)))
        }
        if (total.compareTo(BigDecimal.ZERO) == 0) return

        val sourceCode = "IB-${ro.receiveOrderCode}"
        val payload = SettlementItemPayload(
            itemCode = "SI-IB-${ro.receiveOrderCode}",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = ro.supplierCode,
            sourceType = SettlementSourceType.PURCHASE_INBOUND,
            sourceCode = sourceCode,
            amount = total,
            remark = "采购入库自动生成: RO=${ro.receiveOrderCode}",
        )
        val event = PurchaseInboundSettlementRequested(sourceCode, payload)
        if (eventPublisher.isTransactional) {
            eventPublisher.publish(event)
        } else {
            try {
                eventPublisher.publish(event)
            } catch (e: Exception) {
                log.warn("发布采购入库结算事件失败（不影响主流程）: RO=${ro.receiveOrderCode}, ${e.message}")
            }
        }
    }

    private fun toResponse(ro: ReceiveOrder): ReceiveOrderResponse {
        return ReceiveOrderResponse(
            id = ro.id,
            receiveOrderCode = ro.receiveOrderCode,
            supplierCode = ro.supplierCode,
            warehouseCode = ro.warehouseCode,
            status = ro.status,
            items = ro.items.map {
                ReceiveOrderItemResponse(
                    purchaseOrderCode = it.purchaseOrderCode,
                    skuCode = it.skuCode,
                    quantity = it.quantity
                )
            }
        )
    }
}
