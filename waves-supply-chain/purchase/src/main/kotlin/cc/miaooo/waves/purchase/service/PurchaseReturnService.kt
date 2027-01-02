package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.OutboundOrderStatus
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.inventory.client.InventoryFeignClient
import cc.miaooo.waves.inventory.client.dto.CreateOutboundOrderRequest
import cc.miaooo.waves.inventory.client.dto.OutboundOrderItemDto
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.dto.ReturnItemResponse
import cc.miaooo.waves.purchase.entity.DEFAULT_CURRENCY_CODE
import cc.miaooo.waves.purchase.entity.IDENTITY_EXCHANGE_RATE
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.entity.ReturnItem
import cc.miaooo.waves.purchase.repository.PurchaseReturnRepository
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class PurchaseReturnService(
    private val purchaseReturnRepository: PurchaseReturnRepository,
    private val supplierService: SupplierService,
    private val purchaseOrderService: PurchaseOrderService,
    private val receiveOrderRepository: ReceiveOrderRepository,
    private val goodsFeignClient: GoodsFeignClient,
    private val inventoryFeignClient: InventoryFeignClient,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(PurchaseReturnService::class.java)

    fun create(request: CreatePurchaseReturnRequest): PurchaseReturnResponse {
        if (purchaseReturnRepository.existsByCode(request.returnCode)) {
            throw BusinessException(
                BusinessException.RETURN_CODE_DUPLICATE,
                "退货单编码已存在: ${request.returnCode}"
            )
        }

        if (supplierService.findByCode(request.supplierCode) == null) {
            throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: ${request.supplierCode}"
            )
        }

        val skuCodes = request.items.map { it.skuCode }.toSet()
        validateSkuCodes(skuCodes)

        val linkedPo = request.purchaseOrderCode?.let {
            purchaseOrderService.findByCode(it)
                ?: throw BusinessException(
                    BusinessException.PO_NOT_FOUND,
                    "采购单不存在: $it"
                )
        }

        // 如果关联采购单，按「已收 − 已退（RETURNED 退货单累计）」校验本次退货量，
        // 防止多张退货单合计退超已收量
        if (linkedPo != null) {
            val returnedBySku = returnedQtyBySku(linkedPo.purchaseOrderCode)
            request.items.forEach { item ->
                val poItem = linkedPo.items.find { it.skuCode == item.skuCode }
                    ?: throw BusinessException(
                        BusinessException.PO_NOT_FOUND,
                        "采购单项不存在: PO=${linkedPo.purchaseOrderCode}, SKU=${item.skuCode}"
                    )
                val alreadyReturned = returnedBySku[item.skuCode] ?: 0
                if (item.quantity > poItem.receivedQuantity - alreadyReturned) {
                    throw BusinessException(
                        BusinessException.RECEIVE_QTY_EXCEED,
                        "退货数量超过可退量(已收-已退): SKU=${item.skuCode}, 已收=${poItem.receivedQuantity}, 已退=$alreadyReturned, 本次=${item.quantity}"
                    )
                }
            }
        }

        val purchaseReturn = PurchaseReturn().apply {
            returnCode = request.returnCode
            supplierCode = request.supplierCode
            purchaseOrderCode = request.purchaseOrderCode
            status = PurchaseReturnStatus.DRAFT
            items = request.items.map {
                ReturnItem(it.skuCode, it.quantity, it.unitPrice)
            }.toMutableList()
        }
        purchaseReturnRepository.save(purchaseReturn)
        return toResponse(purchaseReturn)
    }

    fun getByCode(code: String): PurchaseReturnResponse {
        val pr = findByCode(code)
            ?: throw BusinessException(BusinessException.RETURN_NOT_FOUND, "退货单不存在: $code")
        return toResponse(pr)
    }

    fun list(
        pageable: Pageable,
        statuses: List<PurchaseReturnStatus>? = null,
    ): PageResponse<PurchaseReturnResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            purchaseReturnRepository.findAll(pageable)
        } else {
            purchaseReturnRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = PurchaseReturnStatus.entries.associate {
            it.name to purchaseReturnRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun submit(code: String): PurchaseReturnResponse {
        val pr = findByCode(code)
            ?: throw BusinessException(BusinessException.RETURN_NOT_FOUND, "退货单不存在: $code")
        if (pr.status != PurchaseReturnStatus.DRAFT) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅DRAFT状态可提交，当前状态: ${pr.status}"
            )
        }
        pr.status = PurchaseReturnStatus.SUBMITTED
        return toResponse(pr)
    }

    // 防超退确认锁：confirm 的「重跑累计可退校验 → 出库联动 → 置 RETURNED」必须整体串行，
    // 否则两张退货单并发确认时会同时通过校验造成累计超退（check-then-act 竞态，#74 并发单测压出）。
    // in-memory 进程内防线；多实例部署由 PR 的 @Version 乐观锁承接（9001 可重试，#81）。
    private val confirmLock = Any()

    fun confirm(code: String): PurchaseReturnResponse = synchronized(confirmLock) {
        val pr = findByCode(code)
            ?: throw BusinessException(BusinessException.RETURN_NOT_FOUND, "退货单不存在: $code")
        if (pr.status != PurchaseReturnStatus.SUBMITTED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅SUBMITTED状态可确认，当前状态: ${pr.status}"
            )
        }

        // 1. 确认前重跑累计可退校验（排除自身——自身尚未 RETURNED，不参与累计）。
        //    两张退货单在对方确认前各自通过 create 校验时，由此拦截后确认者
        val purchaseOrder = pr.purchaseOrderCode?.let { poCode -> validateReturnableQty(pr, poCode) }

        // 2. 退货成本口径：关联采购单时继承其币种 / 汇率 / 含税口径，未关联时按人民币未税处理；
        //    退货单价剔除可抵扣税后折算为本位币未税退货单价
        val costPlan = planReturnCost(pr, purchaseOrder)

        // 3. 调 inventory 创建并确认 PURCHASE_RETURN 出库单，把实物扣减纳入同一业务闭环，并透传退货成本。
        //    失败则抛出、退货单保持 SUBMITTED，不留半提交状态
        pr.purchaseOrderCode?.let { createAndConfirmReturnOutbound(pr, costPlan) }

        // 4. 状态推进 + 触发结算：生成供应商应付明细（负数冲抵，fire-and-forget 保持现状）
        inheritPurchaseCurrency(pr, purchaseOrder)
        pr.status = PurchaseReturnStatus.RETURNED
        generateSettlementItem(pr, costPlan)
        // 显式落盘（#81）：触发 @Version 乐观锁检查，多实例并发确认同单时后提交者 9001
        purchaseReturnRepository.save(pr)

        toResponse(pr)
    }

    /** 校验本次退货量 ≤ 已收 − 已退（RETURNED 退货单累计；confirm 时排除自身），通过后返回关联采购单。 */
    private fun validateReturnableQty(pr: PurchaseReturn, poCode: String): PurchaseOrder {
        val po = purchaseOrderService.findByCode(poCode)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $poCode")
        val returnedBySku = returnedQtyBySku(poCode, excludeReturnCode = pr.returnCode)
        pr.items.forEach { item ->
            val poItem = po.items.find { it.skuCode == item.skuCode }
                ?: throw BusinessException(
                    BusinessException.PO_NOT_FOUND,
                    "采购单项不存在: PO=$poCode, SKU=${item.skuCode}"
                )
            val alreadyReturned = returnedBySku[item.skuCode] ?: 0
            if (item.quantity > poItem.receivedQuantity - alreadyReturned) {
                throw BusinessException(
                    BusinessException.RECEIVE_QTY_EXCEED,
                    "退货数量超过可退量(已收-已退): PO=$poCode, SKU=${item.skuCode}, 已收=${poItem.receivedQuantity}, 已退=$alreadyReturned, 本次=${item.quantity}"
                )
            }
        }
        return po
    }

    /** 退货成本口径：关联采购单时按其币种快照与含税口径折算，未关联时按人民币未税处理。 */
    private fun planReturnCost(pr: PurchaseReturn, purchaseOrder: PurchaseOrder?): ReturnCostPlan {
        val currency = purchaseOrder?.let { PurchaseCurrency(it.currencyCode, it.exchangeRate) }
            ?: ReturnCostPlanner.DEFAULT_CURRENCY
        return ReturnCostPlanner.plan(
            items = pr.items,
            currency = currency,
            taxIncluded = purchaseOrder?.taxIncluded ?: false,
            taxRate = purchaseOrder?.taxRate ?: PurchaseCostCalculator.ZERO_TAX_RATE,
        )
    }

    /** 把继承自采购单的币种 / 汇率 / 含税口径固化到退货单（出库成功后才写，失败不留半提交状态）。 */
    private fun inheritPurchaseCurrency(pr: PurchaseReturn, purchaseOrder: PurchaseOrder?) {
        pr.currencyCode = purchaseOrder?.currencyCode ?: DEFAULT_CURRENCY_CODE
        pr.exchangeRate = purchaseOrder?.exchangeRate ?: IDENTITY_EXCHANGE_RATE
        pr.taxIncluded = purchaseOrder?.taxIncluded ?: false
        pr.taxRate = purchaseOrder?.taxRate ?: PurchaseCostCalculator.ZERO_TAX_RATE
    }

    /** 关联采购单下 RETURNED 退货单的累计已退量，按 SKU 聚合（仓储查询实现，不改实体）。 */
    private fun returnedQtyBySku(poCode: String, excludeReturnCode: String? = null): Map<String, Int> =
        purchaseReturnRepository.findAll()
            .filter {
                it.purchaseOrderCode == poCode &&
                    it.status == PurchaseReturnStatus.RETURNED &&
                    it.returnCode != excludeReturnCode
            }
            .flatMap { it.items }
            .groupingBy { it.skuCode }
            .fold(0) { acc, item -> acc + item.quantity }

    /** 分摊到某仓库的一行退货：对应退货行成本与本仓出库数量。 */
    private class ReturnOutboundLine(val cost: ReturnLineCost, val quantity: Int)

    private data class ReturnAllocation(val warehouseCode: String, val items: List<ReturnOutboundLine>)

    /**
     * 依据关联采购单的已确认收货记录定位退货仓库，并创建+确认 PURCHASE_RETURN 出库单。
     * 多仓收货时按仓库编码序把退货量确定性分摊到各收货仓库，每仓一张出库单
     * （单仓编码 OB-PR-{退货单码}，多仓 OB-PR-{退货单码}-{仓库码}）。
     */
    private fun createAndConfirmReturnOutbound(pr: PurchaseReturn, costPlan: ReturnCostPlan) {
        val allocations = allocateReturnWarehouses(pr, costPlan)
        allocations.forEach { allocation ->
            val outboundCode = if (allocations.size == 1) {
                "OB-PR-${pr.returnCode}"
            } else {
                "OB-PR-${pr.returnCode}-${allocation.warehouseCode}"
            }
            createReturnOutboundOrder(pr, costPlan, outboundCode, allocation)
            confirmReturnOutboundOrder(outboundCode)
        }
    }

    private fun allocateReturnWarehouses(pr: PurchaseReturn, costPlan: ReturnCostPlan): List<ReturnAllocation> {
        val poCode = pr.purchaseOrderCode
            ?: throw BusinessException(
                BusinessException.RETURN_WAREHOUSE_UNRESOLVED,
                "退货单未关联采购单，无法定位退货仓库: ${pr.returnCode}"
            )
        // 仓库 -> SKU -> 已确认收货量
        val received = mutableMapOf<String, MutableMap<String, Int>>()
        receiveOrderRepository.findAll()
            .filter { it.status == ReceiveOrderStatus.CONFIRMED }
            .forEach { ro ->
                ro.items.filter { it.purchaseOrderCode == poCode }
                    .forEach { item ->
                        received.getOrPut(ro.warehouseCode) { mutableMapOf() }
                            .merge(item.skuCode, item.quantity, Int::plus)
                    }
            }
        val allocations = LinkedHashMap<String, MutableList<ReturnOutboundLine>>()
        for (line in costPlan.lines) {
            val skuCode = line.item.skuCode
            var toAllocate = line.item.quantity
            for (wh in received.keys.sorted()) {
                if (toAllocate == 0) break
                val remainingInWh = received[wh]?.get(skuCode) ?: 0
                if (remainingInWh <= 0) continue
                val take = minOf(remainingInWh, toAllocate)
                received[wh]!![skuCode] = remainingInWh - take
                toAllocate -= take
                allocations.getOrPut(wh) { mutableListOf() }.add(ReturnOutboundLine(line, take))
            }
            if (toAllocate > 0) {
                throw BusinessException(
                    BusinessException.RETURN_WAREHOUSE_UNRESOLVED,
                    "退货量超过该采购单在各仓库的已收记录，无法定位出库仓库: PO=$poCode, SKU=$skuCode, 缺口=$toAllocate"
                )
            }
        }
        return allocations.map { ReturnAllocation(it.key, it.value) }
    }

    private fun createReturnOutboundOrder(
        pr: PurchaseReturn,
        costPlan: ReturnCostPlan,
        outboundOrderCode: String,
        allocation: ReturnAllocation
    ) {
        // 透传退货成本（本位币未税）：库存侧按退货出库数量冲减对应存货成本，而不是按仓内当前均价结转
        val items = allocation.items.map { line ->
            OutboundOrderItemDto(
                skuCode = line.cost.item.skuCode,
                quantity = line.quantity,
                unitCostBase = line.cost.unitCostBase,
                totalCostBase = PurchaseCostCalculator.roundAmount(
                    line.cost.unitCostBase.multiply(BigDecimal(line.quantity)),
                ),
                currencyCode = costPlan.currency.code,
                exchangeRate = costPlan.currency.exchangeRate,
            )
        }
        val request = CreateOutboundOrderRequest(
            outboundOrderCode = outboundOrderCode,
            warehouseCode = allocation.warehouseCode,
            sourceType = "PURCHASE_RETURN",
            sourceCode = pr.returnCode,
            items = items
        )
        try {
            val response = inventoryFeignClient.createOutboundOrder(request)
            // OB_CODE_DUPLICATE：前次确认尝试已创建过该出库单（PURCHASE_RETURN 创建不锁库存），幂等续走
            if (response.code != 200 && response.code != BusinessException.OB_CODE_DUPLICATE) {
                throw BusinessException(
                    BusinessException.RETURN_OUTBOUND_FAILED,
                    "创建退货出库单失败: ${response.message}"
                )
            }
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.RETURN_OUTBOUND_FAILED,
                "调用 inventory 服务创建退货出库单失败: ${e.message}"
            )
        }
    }

    private fun confirmReturnOutboundOrder(outboundOrderCode: String) {
        try {
            val response = inventoryFeignClient.confirmOutboundOrder(outboundOrderCode)
            if (response.code == 200) return
            if (response.code == BusinessException.OB_STATUS_INVALID && outboundAlreadyConfirmed(outboundOrderCode)) {
                // 前次尝试已确认过（CONFIRMED）→ 幂等视为成功；CANCELLED 等其他状态仍按失败处理
                return
            }
            throw BusinessException(
                BusinessException.RETURN_OUTBOUND_FAILED,
                "确认退货出库单失败: ${response.message}"
            )
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.RETURN_OUTBOUND_FAILED,
                "调用 inventory 服务确认退货出库单失败: ${e.message}"
            )
        }
    }

    private fun outboundAlreadyConfirmed(outboundOrderCode: String): Boolean = try {
        inventoryFeignClient.getOutboundOrderByCode(outboundOrderCode).unwrapOrThrow().status ==
            OutboundOrderStatus.CONFIRMED.name
    } catch (e: BusinessException) {
        // 查不到（OB_NOT_FOUND）等业务失败按「未确认」处理，由调用方给出明确错误
        false
    } catch (e: FeignException) {
        false
    }

    /** 负数冲抵的应付明细：原币含税退货总额取负，并透传币种、锁定汇率与本位币 / 税额；零金额退货不生成。 */
    private fun generateSettlementItem(pr: PurchaseReturn, costPlan: ReturnCostPlan) {
        if (costPlan.settlementAmount.signum() == 0) return

        val amount = costPlan.settlementAmount.negate()
        val payload = SettlementItemPayload(
            itemCode = "SI-PR-${pr.returnCode}",
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = pr.supplierCode,
            sourceType = SettlementSourceType.PURCHASE_RETURN,
            sourceCode = pr.returnCode,
            amount = amount,
            remark = "采购退货冲抵: PR=${pr.returnCode}",
            currencyCode = costPlan.currency.code,
            exchangeRate = costPlan.currency.exchangeRate,
            amountBase = PurchaseCostCalculator.roundAmount(amount.multiply(costPlan.currency.exchangeRate)),
            taxAmount = costPlan.settlementTaxAmount.negate(),
        )
        eventPublisher.publishOrWarn(PurchaseReturnSettlementRequested(pr.returnCode, payload), log)
    }

    fun findByCode(code: String): PurchaseReturn? {
        return purchaseReturnRepository.findByCode(code)
    }

    private fun validateSkuCodes(skuCodes: Set<String>) {
        if (skuCodes.isEmpty()) return
        // unwrapOrThrow 透传上游业务错误码，避免上游失败被空列表兜底吞掉后误报本地 GOODS_NOT_FOUND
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

    private fun toResponse(pr: PurchaseReturn): PurchaseReturnResponse {
        return PurchaseReturnResponse(
            id = pr.id,
            returnCode = pr.returnCode,
            supplierCode = pr.supplierCode,
            purchaseOrderCode = pr.purchaseOrderCode,
            status = pr.status,
            items = pr.items.map {
                ReturnItemResponse(
                    skuCode = it.skuCode,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice
                )
            },
            createdAt = pr.createdAt,
            updatedAt = pr.updatedAt,
        )
    }
}
