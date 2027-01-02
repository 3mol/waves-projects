package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CostAllocationMethod
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.purchase.dto.CostAllocationWeightRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.PreviewPurchaseCostChargeRequest
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeAllocationPreviewResponse
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeAllocationResponse
import cc.miaooo.waves.purchase.dto.PurchaseCostChargeResponse
import cc.miaooo.waves.purchase.entity.PurchaseCostCharge
import cc.miaooo.waves.purchase.entity.PurchaseCostChargeAllocation
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import cc.miaooo.waves.purchase.repository.PurchaseCostChargeRepository
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 采购附加费用归集、分摊与红冲（阶段 3 第 3 站）。
 *
 * 过账 / 红冲在同一事务内完成：分摊落账明细 → 计入采购单行或收货单行成本 → 经 Outbox 扇出
 * 存货成本调整（`PurchaseCostAdjusted`，仅可资本化费用）与往来结算明细（`SettlementAdjustmentRequested`）。
 */
@Service
@Transactional
class PurchaseCostChargeService(
    private val chargeRepository: PurchaseCostChargeRepository,
    private val purchaseOrderService: PurchaseOrderService,
    private val receiveOrderRepository: ReceiveOrderRepository,
    private val eventPublisher: EventPublisher,
    private val baseFinanceClient: PurchaseBaseFinanceClient = NoOpPurchaseBaseFinanceClient,
) {

    private val log = LoggerFactory.getLogger(PurchaseCostChargeService::class.java)

    // 防重复过账/红冲锁：「状态校验 → 分摊落账 → 状态推进」必须整体串行，否则并发重复过账会把费用摊两遍。
    // in-memory 进程内防线；多实例部署由费用单与采购单的 @Version 乐观锁承接（9001 可重试）
    private val postLock = Any()

    fun previewAllocation(request: PreviewPurchaseCostChargeRequest): PurchaseCostChargeAllocationPreviewResponse {
        val receiveOrderCode = normalizeReceiveOrderCode(request.receiveOrderCode)
        val terms = resolveTerms(
            request.allocationMethod, request.currencyCode, request.exchangeRate, request.amount, request.weights,
        )
        val target = resolveTarget(request.purchaseOrderCode, receiveOrderCode)
        val allocations = allocate(terms, target)
        return PurchaseCostChargeAllocationPreviewResponse(
            purchaseOrderCode = request.purchaseOrderCode,
            receiveOrderCode = receiveOrderCode,
            allocationMethod = terms.allocationMethod,
            currencyCode = terms.currency.code,
            exchangeRate = terms.currency.exchangeRate,
            amount = terms.amount,
            amountBase = terms.amountBase,
            totalWeightBasis = PurchaseCostCalculator.roundAmount(
                allocations.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, it -> acc.add(it.weightBasis) },
            ),
            allocations = allocations.map(::toAllocationResponse),
        )
    }

    fun create(request: CreatePurchaseCostChargeRequest): PurchaseCostChargeResponse {
        if (chargeRepository.existsByCode(request.chargeCode)) {
            throw BusinessException(
                BusinessException.PURCHASE_COST_CHARGE_DUPLICATE,
                "采购附加费用单编码已存在: ${request.chargeCode}",
            )
        }
        val receiveOrderCode = normalizeReceiveOrderCode(request.receiveOrderCode)
        val costItemType = validateCostItemType(request.costItemType)
        validateCounterparty(request.counterpartyType, request.counterpartyCode)
        val target = resolveTarget(request.purchaseOrderCode, receiveOrderCode)
        val terms = resolveTerms(
            request.allocationMethod, request.currencyCode, request.exchangeRate, request.amount, request.weights,
        )
        // 全部校验通过后才构建实体；草稿即保存一份按当时单据行算出的分摊明细，供过账前预览
        val charge = PurchaseCostCharge().apply {
            chargeCode = request.chargeCode
            purchaseOrderCode = request.purchaseOrderCode
            this.receiveOrderCode = receiveOrderCode
            this.costItemType = costItemType
            allocationMethod = terms.allocationMethod
            capitalizable = request.capitalizable
            currencyCode = terms.currency.code
            exchangeRate = terms.currency.exchangeRate
            amount = terms.amount
            amountBase = terms.amountBase
            counterpartyType = request.counterpartyType
            counterpartyCode = request.counterpartyCode
            generateSettlement = request.generateSettlement
            this.reason = normalizeOptionalText(request.reason)
            status = PurchaseCostChargeStatus.DRAFT
        }
        replaceAllocations(charge, allocate(terms, target))
        chargeRepository.save(charge)
        log.info(
            "新增采购附加费用单: chargeCode={}, PO={}, RO={}, amount={}, currency={}, amountBase={}, operator={}",
            charge.chargeCode, charge.purchaseOrderCode, charge.receiveOrderCode, charge.amount,
            charge.currencyCode, charge.amountBase, AuthContextHolder.currentUserCode(),
        )
        return toResponse(charge)
    }

    fun getByCode(chargeCode: String): PurchaseCostChargeResponse = toResponse(requireCharge(chargeCode))

    fun list(
        pageable: Pageable,
        purchaseOrderCode: String? = null,
        status: PurchaseCostChargeStatus? = null,
    ): PageResponse<PurchaseCostChargeResponse> =
        chargeRepository.search(purchaseOrderCode?.trim()?.takeIf { it.isNotEmpty() }, status, pageable)
            .toResponse(::toResponse)

    fun stats(): StatusStatsResponse {
        val byStatus = PurchaseCostChargeStatus.entries.associate { it.name to chargeRepository.countByStatus(it) }
        return StatusStatsResponse(total = byStatus.values.sum(), byStatus = byStatus)
    }

    fun post(chargeCode: String): PurchaseCostChargeResponse = synchronized(postLock) {
        val charge = requireCharge(chargeCode)
        if (charge.status != PurchaseCostChargeStatus.DRAFT) {
            throw BusinessException(
                BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID,
                "仅DRAFT状态可过账，当前状态: ${charge.status}",
            )
        }
        // 草稿期间单据行可能变化：过账时按当时单据行重算分摊。先算完再改写单据，
        // in-memory profile 下校验失败才不会留下被改了一半的采购单/收货单
        val target = resolveTarget(charge.purchaseOrderCode, charge.receiveOrderCode)
        val terms = termsOf(charge)
        val allocations = allocate(terms, target)

        // in-memory profile 下 findByCode 返回的就是仓储内同一实例：先把单据落账与事件扇出全部做完，
        // 最后才改写费用单自身的状态，中途失败不会留下「显示已过账但未落账」的费用单
        val operatorId = AuthContextHolder.currentUserCode() ?: SYSTEM_OPERATOR
        applyToDocuments(charge, target, allocations, CostAdjustmentType.BLUE_SUPPLEMENT, REASON_POSTED, operatorId)
        replaceAllocations(charge, allocations)
        markPosted(charge, operatorId)
        chargeRepository.save(charge)
        log.info(
            "采购附加费用过账: chargeCode={}, PO={}, RO={}, amountBase={}, capitalizable={}, generateSettlement={}, operator={}",
            charge.chargeCode, charge.purchaseOrderCode, charge.receiveOrderCode, charge.amountBase,
            charge.capitalizable, charge.generateSettlement, charge.operatorId,
        )
        toResponse(charge)
    }

    fun reverse(chargeCode: String, reason: String): PurchaseCostChargeResponse = synchronized(postLock) {
        val original = requireCharge(chargeCode)
        // 红字单（reversedChargeCode 非空）不可再红冲，已 REVERSED 的原单也不可重复红冲
        if (original.status != PurchaseCostChargeStatus.POSTED || original.reversedChargeCode != null) {
            throw BusinessException(
                BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID,
                "仅已过账且未被红冲的正向费用单可红冲，当前状态: ${original.status}",
            )
        }
        val normalizedReason = reason.trim()
        if (normalizedReason.isEmpty()) {
            throw invalid("红冲原因不能为空")
        }
        val reversalCode = original.chargeCode + REVERSAL_CODE_SUFFIX
        if (chargeRepository.existsByCode(reversalCode)) {
            throw BusinessException(
                BusinessException.PURCHASE_COST_CHARGE_DUPLICATE,
                "红字费用单编码已存在: $reversalCode",
            )
        }
        // 原单若挂的是仅含不可资本化费用而已被取消的采购单，仍必须能红冲，否则应付无法冲回
        val target = resolveTarget(original.purchaseOrderCode, original.receiveOrderCode, allowCancelledPo = true)

        val operatorId = AuthContextHolder.currentUserCode() ?: SYSTEM_OPERATOR
        val reversal = buildReversal(original, reversalCode, normalizedReason, operatorId)
        val signedAllocations = reversal.allocations.map { CostAllocation(it.skuCode, it.weightBasis, it.allocatedAmountBase) }
        applyToDocuments(
            reversal, target, signedAllocations, CostAdjustmentType.BLUE_DEDUCTION, REASON_REVERSED, operatorId,
        )
        chargeRepository.save(reversal)

        original.status = PurchaseCostChargeStatus.REVERSED
        original.reversedChargeCode = reversalCode
        chargeRepository.save(original)
        log.info(
            "采购附加费用红冲: chargeCode={}, reversalCode={}, PO={}, RO={}, amountBase={}, reason={}, operator={}",
            original.chargeCode, reversalCode, original.purchaseOrderCode, original.receiveOrderCode,
            reversal.amountBase, normalizedReason, reversal.operatorId,
        )
        toResponse(original)
    }

    // ================================================================================================
    // 分摊目标与费用要素
    // ================================================================================================

    /** 费用分摊目标：采购单，以及收货后补录时关联的已确认收货单。数据在入口处一次查好。 */
    private class AllocationTarget(val purchaseOrder: PurchaseOrder, val receiveOrder: ReceiveOrder?)

    /** 已通过校验的费用经济要素（值对象）：分摊方法、币种快照与原币/本位币金额。 */
    private data class ChargeTerms(
        val allocationMethod: CostAllocationMethod,
        val currency: PurchaseCurrency,
        val amount: BigDecimal,
        val amountBase: BigDecimal,
        val weights: List<CostAllocationWeightRequest>,
    )

    /** 某一 SKU 的分摊金额合计（采购单上同 SKU 多行时合并）。 */
    private data class SkuAmount(val skuCode: String, val amountBase: BigDecimal)

    /** 某张已确认收货单上某 SKU 的实收数量。 */
    private data class ReceivedSkuQuantity(val receiveOrder: ReceiveOrder, val quantity: Int)

    private fun resolveTarget(
        purchaseOrderCode: String,
        receiveOrderCode: String?,
        allowCancelledPo: Boolean = false,
    ): AllocationTarget {
        val purchaseOrder = purchaseOrderService.findByCode(purchaseOrderCode)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $purchaseOrderCode")
        if (!allowCancelledPo && purchaseOrder.status == PurchaseOrderStatus.CANCELLED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "已取消的采购单不可归集附加费用: $purchaseOrderCode",
            )
        }
        val receiveOrder = receiveOrderCode?.let { code ->
            val ro = receiveOrderRepository.findByCode(code)
                ?: throw BusinessException(BusinessException.RO_NOT_FOUND, "收货单不存在: $code")
            val belongsToPo = ro.items.any { it.purchaseOrderCode == purchaseOrderCode }
            if (ro.status != ReceiveOrderStatus.CONFIRMED || !belongsToPo) {
                throw invalid("费用单关联的收货单必须已确认且属于该采购单: PO=$purchaseOrderCode, RO=$code")
            }
            ro
        }
        return AllocationTarget(purchaseOrder, receiveOrder)
    }

    private fun resolveTerms(
        allocationMethod: CostAllocationMethod,
        currencyCode: String,
        exchangeRate: BigDecimal?,
        amount: BigDecimal,
        weights: List<CostAllocationWeightRequest>,
    ): ChargeTerms {
        val normalizedAmount = PurchaseCostCalculator.roundAmount(amount)
        if (normalizedAmount.signum() <= 0) {
            throw invalid("费用金额按 4 位小数舍入后必须大于 0: $amount")
        }
        val currency = baseFinanceClient.lockCurrency(currencyCode, exchangeRate)
        val distinctSkus = weights.map { it.skuCode }.toSet()
        if (distinctSkus.size != weights.size) {
            throw invalid("权重行 SKU 重复: ${weights.joinToString(", ") { it.skuCode }}")
        }
        return ChargeTerms(
            allocationMethod = allocationMethod,
            currency = currency,
            amount = normalizedAmount,
            amountBase = PurchaseCostCalculator.roundAmount(normalizedAmount.multiply(currency.exchangeRate)),
            weights = weights,
        )
    }

    /** 过账时从已落库的费用单还原经济要素；按权重分摊的权重取自草稿期落库的分摊明细。 */
    private fun termsOf(charge: PurchaseCostCharge): ChargeTerms = ChargeTerms(
        allocationMethod = charge.allocationMethod,
        currency = PurchaseCurrency(charge.currencyCode, charge.exchangeRate),
        amount = charge.amount,
        amountBase = charge.amountBase,
        weights = charge.allocations.map { CostAllocationWeightRequest(it.skuCode, it.weightBasis) },
    )

    private fun allocate(terms: ChargeTerms, target: AllocationTarget): List<CostAllocation> {
        val weightsBySku = terms.weights.associateBy { it.skuCode }
        val lines = allocationLines(target).map { line ->
            // 自定义权重只对 BY_WEIGHT 有意义，其余分摊方法不读取该字段
            if (terms.allocationMethod == CostAllocationMethod.BY_WEIGHT) {
                line.copy(weight = weightsBySku[line.skuCode]?.weight)
            } else {
                line
            }
        }
        return PurchaseCostAllocator.allocate(terms.amountBase, terms.allocationMethod, lines)
    }

    /** 分摊候选行：挂采购单时为采购单行；挂收货单时为该收货单上属于此采购单的行（未税货款取自采购单行未税单价）。 */
    private fun allocationLines(target: AllocationTarget): List<CostAllocationLine> {
        val receiveOrder = target.receiveOrder ?: return target.purchaseOrder.items.map { poItem ->
            CostAllocationLine(poItem.skuCode, poItem.quantity, poItem.lineExclTaxAmount())
        }
        val purchaseOrderCode = target.purchaseOrder.purchaseOrderCode
        return receiveOrder.items
            .filter { it.purchaseOrderCode == purchaseOrderCode }
            .map { roItem ->
                val poItem = target.purchaseOrder.items.firstOrNull { it.skuCode == roItem.skuCode }
                val amountExclTax = poItem?.let {
                    PurchaseCostCalculator.roundAmount(it.unitPriceExclTax.multiply(BigDecimal(roItem.quantity)))
                } ?: PurchaseCostCalculator.ZERO_AMOUNT
                CostAllocationLine(roItem.skuCode, roItem.quantity, amountExclTax)
            }
    }

    private fun validateCostItemType(costItemType: String): String {
        val normalized = costItemType.trim()
        if (normalized.isEmpty()) {
            throw invalid("费用项类型不能为空")
        }
        baseFinanceClient.validateDictCodes(
            PurchaseBaseFinanceClient.COST_ITEM_TYPE_DICT_TYPE,
            listOf(normalized),
            BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID,
        )
        return normalized
    }

    private fun validateCounterparty(counterpartyType: CounterpartyType, counterpartyCode: String) {
        if (counterpartyType != CounterpartyType.SUPPLIER && counterpartyType != CounterpartyType.LOGISTICS) {
            throw invalid("附加费用往来方类型仅支持 SUPPLIER / LOGISTICS: $counterpartyType")
        }
        if (counterpartyCode.isBlank()) {
            throw invalid("往来方编码不能为空")
        }
    }

    // ================================================================================================
    // 过账 / 红冲的落账与事件扇出
    // ================================================================================================

    /**
     * 把一张已带符号分摊明细的费用单（过账为正、红冲为负）计入单据成本并扇出联动事件。
     * 正向与红冲走同一段代码，靠金额符号天然对称。
     */
    private fun applyToDocuments(
        charge: PurchaseCostCharge,
        target: AllocationTarget,
        allocations: List<CostAllocation>,
        adjustmentType: CostAdjustmentType,
        reasonCode: String,
        operatorId: String,
    ) {
        val purchaseOrder = target.purchaseOrder
        if (!charge.capitalizable) {
            // 不可资本化费用只进往来结算：不动采购单行 / 收货单行成本，也不发存货成本调整
            publishSettlementEvent(charge)
            return
        }

        val accumulator = ReceiveCostAccumulator()
        val receiveOrder = target.receiveOrder
        if (receiveOrder == null) {
            applyToPurchaseOrderLines(purchaseOrder, allocations)
            pushReceivedPortion(purchaseOrder, allocations, accumulator)
        } else {
            for (skuAmount in totalsBySku(allocations)) {
                if (skuAmount.amountBase.signum() != 0) {
                    accumulator.record(receiveOrder, skuAmount.skuCode, skuAmount.amountBase)
                }
            }
        }
        // 采购单头的附加费汇总只统计可资本化部分，红冲时金额为负、自然减回
        purchaseOrder.extraCostTotalBase = purchaseOrder.extraCostTotalBase.add(charge.amountBase)

        // 显式落盘触发 @Version 乐观锁（与收货确认推进采购单的约定一致，#81）
        purchaseOrderService.save(purchaseOrder)
        for (touched in accumulator.receiveOrders) {
            receiveOrderRepository.save(touched)
        }

        val source = CostAdjustmentSource(
            documentCode = charge.chargeCode,
            purchaseOrderCode = charge.purchaseOrderCode,
            adjustmentType = adjustmentType,
            reasonCode = reasonCode,
            reasonDetail = "采购附加费用${if (adjustmentType == CostAdjustmentType.BLUE_DEDUCTION) "红冲" else "分摊"}: " +
                "费用单=${charge.chargeCode}, 费用项=${charge.costItemType}, 原因=${charge.reason.orEmpty()}",
            operatorId = operatorId,
        )
        for (event in accumulator.toEvents(source)) {
            eventPublisher.publishOrWarn(event, log)
        }
        publishSettlementEvent(charge)
    }

    /** 仅挂采购单的费用：把各行分摊额累加到采购单行的已分摊附加费，并重算到仓单位成本。 */
    private fun applyToPurchaseOrderLines(purchaseOrder: PurchaseOrder, allocations: List<CostAllocation>) {
        val items = purchaseOrder.items
        // 分摊明细与采购单行按下标一一对应（分摊目标就是采购单行集合本身）。已分摊附加费的采购单被禁止编辑，
        // 正常不会不一致；这里兜住存量脏数据，避免下标越界落成 500
        if (items.size != allocations.size) {
            throw invalid(
                "采购单行与费用单分摊明细不一致，无法落账: PO=${purchaseOrder.purchaseOrderCode}, " +
                    "行数=${items.size}, 分摊行数=${allocations.size}",
            )
        }
        for (index in items.indices) {
            val poItem = items[index]
            poItem.allocatedExtraCostBase = poItem.allocatedExtraCostBase.add(allocations[index].allocatedAmountBase)
            poItem.landedUnitCostBase = PurchaseCostCalculator.landedUnitCostBase(
                poItem.lineExclTaxAmount(),
                purchaseOrder.exchangeRate,
                poItem.allocatedExtraCostBase,
                poItem.quantity,
            )
        }
    }

    /**
     * 仅挂采购单的费用在过账时若已有已确认收货单：按「该 SKU 已收量 / 采购单行数量」切出已收部分的附加费，
     * 同步更新对应收货单行成本；未收货的剩余比例留在采购单行，由后续收货单确认时继承。
     * 整单全收时已收部分恰等于行分摊额，各收货单分到的金额之和与之精确相等。
     */
    private fun pushReceivedPortion(
        purchaseOrder: PurchaseOrder,
        allocations: List<CostAllocation>,
        accumulator: ReceiveCostAccumulator,
    ) {
        val items = purchaseOrder.items
        if (items.none { it.receivedQuantity > 0 }) return
        val confirmed = receiveOrderRepository.findConfirmedByPurchaseOrderCodes(listOf(purchaseOrder.purchaseOrderCode))
        if (confirmed.isEmpty()) return

        for (index in items.indices) {
            val poItem = items[index]
            if (poItem.receivedQuantity <= 0 || allocations[index].allocatedAmountBase.signum() == 0) continue
            val receivedPortion = PurchaseCostCalculator.divideAmount(
                allocations[index].allocatedAmountBase.multiply(BigDecimal(poItem.receivedQuantity)),
                BigDecimal(poItem.quantity),
            )
            splitToReceivedLines(purchaseOrder.purchaseOrderCode, poItem.skuCode, receivedPortion, confirmed, accumulator)
        }
    }

    /** 把某 SKU 的已收部分附加费按各收货单该 SKU 实收量切分（末单吞尾差），记入收货单行成本。 */
    private fun splitToReceivedLines(
        purchaseOrderCode: String,
        skuCode: String,
        receivedPortion: BigDecimal,
        confirmedOrders: List<ReceiveOrder>,
        accumulator: ReceiveCostAccumulator,
    ) {
        val received = confirmedOrders.mapNotNull { ro ->
            val quantity = ro.items
                .filter { it.purchaseOrderCode == purchaseOrderCode && it.skuCode == skuCode }
                .sumOf { it.quantity }
            if (quantity > 0) ReceivedSkuQuantity(ro, quantity) else null
        }
        if (received.isEmpty()) return
        val shares = PurchaseCostAllocator.allocate(
            receivedPortion,
            CostAllocationMethod.BY_QUANTITY,
            received.map { CostAllocationLine(skuCode, it.quantity, PurchaseCostCalculator.ZERO_AMOUNT) },
        )
        for ((receivedSku, share) in received.zip(shares)) {
            accumulator.record(receivedSku.receiveOrder, skuCode, share.allocatedAmountBase)
        }
    }

    private fun totalsBySku(allocations: List<CostAllocation>): List<SkuAmount> {
        val totals = LinkedHashMap<String, BigDecimal>()
        for (allocation in allocations) {
            totals.merge(allocation.skuCode, allocation.allocatedAmountBase, BigDecimal::add)
        }
        return totals.map { (skuCode, amountBase) -> SkuAmount(skuCode, amountBase) }
    }

    private fun publishSettlementEvent(charge: PurchaseCostCharge) {
        if (!charge.generateSettlement || charge.amountBase.signum() == 0) return
        val payload = SettlementItemPayload(
            itemCode = SETTLEMENT_ITEM_PREFIX + charge.chargeCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = charge.counterpartyType,
            counterpartyCode = charge.counterpartyCode,
            sourceType = SettlementSourceType.PURCHASE_EXTRA_COST,
            sourceCode = charge.chargeCode,
            amount = charge.amount,
            currencyCode = charge.currencyCode,
            exchangeRate = charge.exchangeRate,
            amountBase = charge.amountBase,
            remark = "采购附加费用: 费用单=${charge.chargeCode}, 费用项=${charge.costItemType}, PO=${charge.purchaseOrderCode}",
        )
        eventPublisher.publishOrWarn(SettlementAdjustmentRequested(charge.chargeCode, payload), log)
    }

    private fun markPosted(charge: PurchaseCostCharge, operatorId: String) {
        charge.status = PurchaseCostChargeStatus.POSTED
        charge.operatorId = operatorId
        charge.postedAt = LocalDateTime.now()
    }

    /** 红字费用单沿用原单的分摊明细并整体取负：保证冲回金额与当初落账金额逐行精确对称。 */
    private fun buildReversal(
        original: PurchaseCostCharge,
        reversalCode: String,
        reason: String,
        operatorId: String,
    ): PurchaseCostCharge =
        PurchaseCostCharge().apply {
            chargeCode = reversalCode
            purchaseOrderCode = original.purchaseOrderCode
            receiveOrderCode = original.receiveOrderCode
            costItemType = original.costItemType
            allocationMethod = original.allocationMethod
            capitalizable = original.capitalizable
            currencyCode = original.currencyCode
            exchangeRate = original.exchangeRate
            amount = original.amount.negate()
            amountBase = original.amountBase.negate()
            counterpartyType = original.counterpartyType
            counterpartyCode = original.counterpartyCode
            generateSettlement = original.generateSettlement
            status = PurchaseCostChargeStatus.POSTED
            reversedChargeCode = original.chargeCode
            this.reason = reason
            this.operatorId = operatorId
            postedAt = LocalDateTime.now()
            allocations = original.allocations.map {
                PurchaseCostChargeAllocation(it.skuCode, it.weightBasis, it.allocatedAmountBase.negate())
            }.toMutableList()
        }

    /** 原地替换分摊明细：复用同一集合实例，保证 db profile 下 orphanRemoval 能删掉旧明细行。 */
    private fun replaceAllocations(charge: PurchaseCostCharge, allocations: List<CostAllocation>) {
        charge.allocations.clear()
        for (allocation in allocations) {
            charge.allocations += PurchaseCostChargeAllocation(
                allocation.skuCode,
                allocation.weightBasis,
                allocation.allocatedAmountBase,
            )
        }
    }

    // ================================================================================================
    // 查询与转换
    // ================================================================================================

    private fun requireCharge(chargeCode: String): PurchaseCostCharge =
        chargeRepository.findByCode(chargeCode)
            ?: throw BusinessException(BusinessException.PURCHASE_COST_CHARGE_NOT_FOUND, "采购附加费用单不存在: $chargeCode")

    private fun toResponse(charge: PurchaseCostCharge) = PurchaseCostChargeResponse(
        id = charge.id,
        chargeCode = charge.chargeCode,
        purchaseOrderCode = charge.purchaseOrderCode,
        receiveOrderCode = charge.receiveOrderCode,
        costItemType = charge.costItemType,
        allocationMethod = charge.allocationMethod,
        capitalizable = charge.capitalizable,
        currencyCode = charge.currencyCode,
        exchangeRate = charge.exchangeRate,
        amount = charge.amount,
        amountBase = charge.amountBase,
        counterpartyType = charge.counterpartyType,
        counterpartyCode = charge.counterpartyCode,
        generateSettlement = charge.generateSettlement,
        status = charge.status,
        reversedChargeCode = charge.reversedChargeCode,
        reason = charge.reason,
        operatorId = charge.operatorId,
        postedAt = charge.postedAt,
        allocations = charge.allocations.map(::toAllocationResponse),
        createdAt = charge.createdAt,
        updatedAt = charge.updatedAt,
    )

    private fun toAllocationResponse(allocation: PurchaseCostChargeAllocation) = PurchaseCostChargeAllocationResponse(
        skuCode = allocation.skuCode,
        weightBasis = allocation.weightBasis,
        allocatedAmountBase = allocation.allocatedAmountBase,
    )

    private fun toAllocationResponse(allocation: CostAllocation) = PurchaseCostChargeAllocationResponse(
        skuCode = allocation.skuCode,
        weightBasis = allocation.weightBasis,
        allocatedAmountBase = allocation.allocatedAmountBase,
    )

    companion object {
        private const val REVERSAL_CODE_SUFFIX = "-REV"
        private const val SETTLEMENT_ITEM_PREFIX = "SI-PCC-"
        private const val REASON_POSTED = "PURCHASE_EXTRA_COST"
        private const val REASON_REVERSED = "PURCHASE_EXTRA_COST_REVERSED"
        private const val SYSTEM_OPERATOR = "SYSTEM"

        private fun normalizeReceiveOrderCode(receiveOrderCode: String?): String? =
            receiveOrderCode?.trim()?.takeIf { it.isNotEmpty() }

        private fun normalizeOptionalText(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }

        private fun invalid(message: String) =
            BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID, message)
    }
}
