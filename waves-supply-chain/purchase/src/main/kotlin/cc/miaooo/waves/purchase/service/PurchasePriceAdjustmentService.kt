package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.enum.CostAdjustmentType
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.ReceiveOrderStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PurchaseCostAdjusted
import cc.miaooo.waves.common.event.PurchaseCostAdjustedPayload
import cc.miaooo.waves.common.event.SettlementAdjustmentRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.purchase.dto.CreatePurchasePriceAdjustmentRequest
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentItemRequest
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentItemResponse
import cc.miaooo.waves.purchase.dto.PurchasePriceAdjustmentResponse
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustmentItem
import cc.miaooo.waves.purchase.entity.ReceiveOrder
import cc.miaooo.waves.purchase.entity.ReceiveOrderItem
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import cc.miaooo.waves.purchase.repository.PurchasePriceAdjustmentRepository
import cc.miaooo.waves.purchase.repository.ReceiveOrderRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * 采购事后价差调账单（红冲 / 蓝减 / 蓝补，阶段 3 第 3 站）。
 *
 * 调账单不直接改写任何采购单据成本：过账时经 Outbox 扇出
 * 存货成本调整（`PurchaseCostAdjusted`，按 `仓库:SKU` 分 key）与结算调账（`SettlementAdjustmentRequested`），
 * 由 waves-inventory 与 waves-settlement 各自幂等消费。
 */
@Service
@Transactional
class PurchasePriceAdjustmentService(
    private val adjustmentRepository: PurchasePriceAdjustmentRepository,
    private val receiveOrderRepository: ReceiveOrderRepository,
    private val eventPublisher: EventPublisher,
) {

    private val log = LoggerFactory.getLogger(PurchasePriceAdjustmentService::class.java)

    // 防重复过账/取消锁：「状态校验 → 扇出事件 → 状态推进」必须整体串行，否则并发重复过账会把同一调账发两遍。
    // in-memory 进程内防线；多实例部署由调账单的 @Version 乐观锁承接（9001 可重试）
    private val postLock = Any()

    fun create(request: CreatePurchasePriceAdjustmentRequest): PurchasePriceAdjustmentResponse {
        if (adjustmentRepository.existsByCode(request.adjustmentCode)) {
            throw BusinessException(
                BusinessException.PURCHASE_PRICE_ADJUSTMENT_DUPLICATE,
                "采购价差调账单编码已存在: ${request.adjustmentCode}",
            )
        }
        val receiveOrder = requireConfirmedReceiveOrder(request.receiveOrderCode)
        // 先完成全部校验再构建实体，任一校验失败都不会留下半成品单据
        val content = validatedContent(request, receiveOrder)

        val adjustment = PurchasePriceAdjustment().apply {
            adjustmentCode = request.adjustmentCode
            purchaseOrderCode = content.purchaseOrderCode
            this.receiveOrderCode = receiveOrder.receiveOrderCode
            warehouseCode = receiveOrder.warehouseCode
            adjustmentType = request.adjustmentType
            snapshotMode = request.snapshotMode
            adjustSettlement = request.adjustSettlement
            currencyCode = content.currency.code
            exchangeRate = content.currency.exchangeRate
            totalDeltaAmount = PurchaseCostCalculator.roundAmount(
                content.items.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, it -> acc.add(it.deltaAmount) },
            )
            totalDeltaCostBase = PurchaseCostCalculator.roundAmount(
                content.items.fold(PurchaseCostCalculator.ZERO_AMOUNT) { acc, it -> acc.add(it.deltaCostBase) },
            )
            reasonCode = content.reasonCode
            reasonDetail = content.reasonDetail
            status = PurchasePriceAdjustmentStatus.DRAFT
            items = content.items.toMutableList()
        }
        adjustmentRepository.save(adjustment)
        log.info(
            "新增采购价差调账单: adjustmentCode={}, RO={}, PO={}, type={}, totalDeltaAmount={}, totalDeltaCostBase={}, operator={}",
            adjustment.adjustmentCode, adjustment.receiveOrderCode, adjustment.purchaseOrderCode,
            adjustment.adjustmentType, adjustment.totalDeltaAmount, adjustment.totalDeltaCostBase,
            AuthContextHolder.currentUserCode(),
        )
        return toResponse(adjustment)
    }

    fun getByCode(adjustmentCode: String): PurchasePriceAdjustmentResponse =
        toResponse(requireAdjustment(adjustmentCode))

    fun list(
        pageable: Pageable,
        purchaseOrderCode: String? = null,
        receiveOrderCode: String? = null,
        status: PurchasePriceAdjustmentStatus? = null,
    ): PageResponse<PurchasePriceAdjustmentResponse> = adjustmentRepository
        .search(
            purchaseOrderCode?.trim()?.takeIf { it.isNotEmpty() },
            receiveOrderCode?.trim()?.takeIf { it.isNotEmpty() },
            status,
            pageable,
        )
        .toResponse(::toResponse)

    fun stats(): StatusStatsResponse {
        val byStatus = PurchasePriceAdjustmentStatus.entries.associate { it.name to adjustmentRepository.countByStatus(it) }
        return StatusStatsResponse(total = byStatus.values.sum(), byStatus = byStatus)
    }

    fun post(adjustmentCode: String): PurchasePriceAdjustmentResponse = synchronized(postLock) {
        val adjustment = requireAdjustment(adjustmentCode)
        if (adjustment.status != PurchasePriceAdjustmentStatus.DRAFT) {
            throw statusInvalid("仅DRAFT状态可过账", adjustment.status)
        }
        // 结算调账的往来方取收货单供应商：收货单已不存在时无法确定应付归属，拒绝过账
        val receiveOrder = receiveOrderRepository.findByCode(adjustment.receiveOrderCode)
            ?: throw BusinessException(
                BusinessException.RO_NOT_FOUND,
                "收货单不存在: ${adjustment.receiveOrderCode}",
            )

        adjustment.status = PurchasePriceAdjustmentStatus.POSTED
        adjustment.operatorId = AuthContextHolder.currentUserCode() ?: SYSTEM_OPERATOR
        adjustment.postedAt = LocalDateTime.now()
        adjustmentRepository.save(adjustment)

        publishCostAdjustments(adjustment)
        publishSettlementAdjustment(adjustment, receiveOrder.supplierCode)
        log.info(
            "采购价差调账过账: adjustmentCode={}, RO={}, type={}, totalDeltaAmount={}, totalDeltaCostBase={}, adjustSettlement={}, operator={}",
            adjustment.adjustmentCode, adjustment.receiveOrderCode, adjustment.adjustmentType,
            adjustment.totalDeltaAmount, adjustment.totalDeltaCostBase, adjustment.adjustSettlement, adjustment.operatorId,
        )
        toResponse(adjustment)
    }

    fun cancel(adjustmentCode: String): PurchasePriceAdjustmentResponse = synchronized(postLock) {
        val adjustment = requireAdjustment(adjustmentCode)
        if (adjustment.status != PurchasePriceAdjustmentStatus.DRAFT) {
            throw statusInvalid("仅DRAFT状态可取消", adjustment.status)
        }
        adjustment.status = PurchasePriceAdjustmentStatus.CANCELLED
        log.info(
            "采购价差调账单取消: adjustmentCode={}, operator={}",
            adjustment.adjustmentCode, AuthContextHolder.currentUserCode(),
        )
        toResponse(adjustment)
    }

    // ================================================================================================
    // 校验
    // ================================================================================================

    /** 已通过校验的调账单内容（值对象）。 */
    private class AdjustmentContent(
        val purchaseOrderCode: String,
        val currency: PurchaseCurrency,
        val reasonCode: String,
        val reasonDetail: String,
        val items: List<PurchasePriceAdjustmentItem>,
    )

    private fun requireConfirmedReceiveOrder(receiveOrderCode: String): ReceiveOrder {
        val receiveOrder = receiveOrderRepository.findByCode(receiveOrderCode)
            ?: throw BusinessException(BusinessException.RO_NOT_FOUND, "收货单不存在: $receiveOrderCode")
        if (receiveOrder.status != ReceiveOrderStatus.CONFIRMED) {
            throw invalid("调账单只能关联已确认的收货单: RO=$receiveOrderCode, status=${receiveOrder.status}")
        }
        return receiveOrder
    }

    private fun validatedContent(
        request: CreatePurchasePriceAdjustmentRequest,
        receiveOrder: ReceiveOrder,
    ): AdjustmentContent {
        if (request.adjustmentType == CostAdjustmentType.MANUAL_REVALUATION) {
            throw invalid("采购价差调账仅支持 RED_REVERSAL / BLUE_DEDUCTION / BLUE_SUPPLEMENT")
        }
        val reasonCode = request.reasonCode.trim()
        val reasonDetail = request.reasonDetail.trim()
        if (reasonCode.isEmpty() || reasonDetail.isEmpty()) {
            throw invalid("原因码与原因说明不能为空")
        }
        if (reasonCode.length > REASON_CODE_MAX_LENGTH) {
            throw invalid("原因码长度不能超过 $REASON_CODE_MAX_LENGTH 个字符")
        }
        if (reasonDetail.length > REASON_DETAIL_MAX_LENGTH) {
            throw invalid("原因说明长度不能超过 $REASON_DETAIL_MAX_LENGTH 个字符")
        }

        if (request.items.isEmpty()) {
            throw invalid("调账明细不能为空")
        }
        val seenSkus = HashSet<String>()
        val items = ArrayList<PurchasePriceAdjustmentItem>(request.items.size)
        var purchaseOrderCode: String? = null
        var currency: PurchaseCurrency? = null
        for (requestItem in request.items) {
            if (!seenSkus.add(requestItem.skuCode)) {
                // 同一 SKU 只允许一行：库存侧按 (adjustmentCode, skuCode) 幂等落账，重复行会被当成重投丢弃
                throw invalid("调账明细 SKU 重复: ${requestItem.skuCode}")
            }
            val matchedLines = receiveOrder.items.filter { it.skuCode == requestItem.skuCode }
            if (matchedLines.isEmpty()) {
                throw invalid("调账明细 SKU 不在收货单中: RO=${receiveOrder.receiveOrderCode}, SKU=${requestItem.skuCode}")
            }
            val originalQty = matchedLines.sumOf { it.quantity }
            val lineCurrency = currencyOf(matchedLines, receiveOrder.receiveOrderCode, requestItem.skuCode)
            val linePurchaseOrderCode = singlePurchaseOrderCode(matchedLines, receiveOrder.receiveOrderCode, requestItem.skuCode)
            if (purchaseOrderCode == null) {
                purchaseOrderCode = linePurchaseOrderCode
                currency = lineCurrency
            } else {
                // 调账单头只有单值 purchase_order_code / currency_code：明细必须落在同一采购单、同一币种快照上
                if (purchaseOrderCode != linePurchaseOrderCode) {
                    throw invalid("一张调账单的明细必须属于同一张采购单，请按采购单拆分: ${request.items.joinToString(", ") { it.skuCode }}")
                }
                if (currency != lineCurrency) {
                    throw invalid("收货单明细的币种快照不一致，无法调账: RO=${receiveOrder.receiveOrderCode}")
                }
            }
            items += toAdjustmentItem(requestItem, originalQty, request.adjustmentType)
        }
        // 走到这里至少处理过一行（上面已拦截空明细），两个头字段必然已赋值
        return AdjustmentContent(
            purchaseOrderCode = checkNotNull(purchaseOrderCode),
            currency = checkNotNull(currency),
            reasonCode = reasonCode,
            reasonDetail = reasonDetail,
            items = items,
        )
    }

    /** 收货单行所属采购单：同一 SKU 的多行必须来自同一张采购单，否则调账事件无法归属。 */
    private fun singlePurchaseOrderCode(
        matchedLines: List<ReceiveOrderItem>,
        receiveOrderCode: String,
        skuCode: String,
    ): String {
        val codes = matchedLines.map { it.purchaseOrderCode }.distinct()
        val code = codes.singleOrNull()
        if (code == null) {
            throw invalid("收货单上该 SKU 的行来自多张采购单，无法调账: RO=$receiveOrderCode, SKU=$skuCode")
        }
        return code
    }

    private fun currencyOf(
        matchedLines: List<ReceiveOrderItem>,
        receiveOrderCode: String,
        skuCode: String,
    ): PurchaseCurrency {
        val first = matchedLines.first()
        val currency = PurchaseCurrency(first.currencyCode, first.exchangeRate)
        // 确认收货时已校验同单币种一致，这里只防历史脏数据：币种快照不一致的 SKU 不能合并到一张调账单
        if (matchedLines.any { it.currencyCode != currency.code || it.exchangeRate.compareTo(currency.exchangeRate) != 0 }) {
            throw invalid("收货单上该 SKU 各行币种快照不一致，无法调账: RO=$receiveOrderCode, SKU=$skuCode")
        }
        return currency
    }

    /** 按调账类型校验数量与金额符号规则，通过后规范化为 4 位小数。 */
    private fun toAdjustmentItem(
        requestItem: PurchasePriceAdjustmentItemRequest,
        originalQty: Int,
        adjustmentType: CostAdjustmentType,
    ): PurchasePriceAdjustmentItem {
        val deltaAmount = PurchaseCostCalculator.roundAmount(requestItem.deltaAmount)
        val deltaCostBase = PurchaseCostCalculator.roundAmount(requestItem.deltaCostBase)
        val amountNegative = deltaAmount.signum() < 0
        val amountPositive = deltaAmount.signum() > 0
        val costNegative = deltaCostBase.signum() < 0
        val costPositive = deltaCostBase.signum() > 0
        val qty = requestItem.adjustQty
        // 红冲数量用 Long 取负再比较，规避 Int.MIN_VALUE 取负溢出
        val reversalQtyInRange = qty < 0 && -qty.toLong() <= originalQty.toLong()
        val violation = when (adjustmentType) {
            CostAdjustmentType.RED_REVERSAL -> firstViolation(
                "数量调整必须为负" to (qty < 0),
                "数量调整绝对值不能超过该SKU收货量($originalQty)" to reversalQtyInRange,
                "原币调账额必须为负" to amountNegative,
                "本位币成本调账额必须为负" to costNegative,
            )
            CostAdjustmentType.BLUE_DEDUCTION -> firstViolation(
                "数量调整必须为0" to (qty == 0),
                "原币调账额必须为负" to amountNegative,
                "本位币成本调账额必须为负" to costNegative,
            )
            CostAdjustmentType.BLUE_SUPPLEMENT -> firstViolation(
                "数量调整必须为0" to (qty == 0),
                "原币调账额必须为正" to amountPositive,
                "本位币成本调账额必须为正" to costPositive,
            )
            CostAdjustmentType.MANUAL_REVALUATION -> "采购价差调账不支持人工重估类型"
        }
        if (violation != null) {
            throw invalid(
                "调账明细不符合规则: SKU=${requestItem.skuCode}, adjustQty=$qty, " +
                    "deltaAmount=$deltaAmount, deltaCostBase=$deltaCostBase, 原因=$violation",
            )
        }
        return PurchasePriceAdjustmentItem(
            skuCode = requestItem.skuCode,
            originalQty = originalQty,
            adjustQty = qty,
            deltaUnitPrice = requestItem.deltaUnitPrice?.let { PurchaseCostCalculator.roundAmount(it) },
            deltaAmount = deltaAmount,
            deltaCostBase = deltaCostBase,
        )
    }

    private fun firstViolation(vararg rules: Pair<String, Boolean>): String? =
        rules.firstOrNull { !it.second }?.first

    // ================================================================================================
    // 过账事件扇出
    // ================================================================================================

    /** 逐明细按 `仓库:SKU` 发布存货成本调整；数量与金额符号原样透传，由库存侧按快照修改模式落账。 */
    private fun publishCostAdjustments(adjustment: PurchasePriceAdjustment) {
        val operatorId = adjustment.operatorId ?: SYSTEM_OPERATOR
        for (item in adjustment.items) {
            val event = PurchaseCostAdjusted(
                aggregateId = "${adjustment.warehouseCode}:${item.skuCode}",
                payload = PurchaseCostAdjustedPayload(
                    adjustmentCode = adjustment.adjustmentCode,
                    purchaseOrderCode = adjustment.purchaseOrderCode,
                    receiveOrderCode = adjustment.receiveOrderCode,
                    sourceInboundCode = "IB-${adjustment.receiveOrderCode}",
                    warehouseCode = adjustment.warehouseCode,
                    skuCode = item.skuCode,
                    adjustmentType = adjustment.adjustmentType,
                    snapshotMode = adjustment.snapshotMode,
                    originalBatchQty = item.originalQty,
                    deltaQty = item.adjustQty,
                    deltaCostBase = item.deltaCostBase,
                    reasonCode = adjustment.reasonCode,
                    reasonDetail = adjustment.reasonDetail,
                    operatorId = operatorId,
                ),
            )
            eventPublisher.publishOrWarn(event, log)
        }
    }

    /** 同步调整供应商应付：原币含税调账额（可正可负），本位币金额按锁定汇率折算。 */
    private fun publishSettlementAdjustment(adjustment: PurchasePriceAdjustment, supplierCode: String) {
        if (!adjustment.adjustSettlement || adjustment.totalDeltaAmount.signum() == 0) return
        val payload = SettlementItemPayload(
            itemCode = SETTLEMENT_ITEM_PREFIX + adjustment.adjustmentCode,
            direction = SettlementDirection.PAYABLE,
            counterpartyType = CounterpartyType.SUPPLIER,
            counterpartyCode = supplierCode,
            sourceType = SettlementSourceType.PURCHASE_PRICE_ADJUSTMENT,
            sourceCode = adjustment.adjustmentCode,
            amount = adjustment.totalDeltaAmount,
            currencyCode = adjustment.currencyCode,
            exchangeRate = adjustment.exchangeRate,
            amountBase = PurchaseCostCalculator.roundAmount(
                adjustment.totalDeltaAmount.multiply(adjustment.exchangeRate),
            ),
            remark = "采购价差调账: 调账单=${adjustment.adjustmentCode}, 类型=${adjustment.adjustmentType}, " +
                "RO=${adjustment.receiveOrderCode}, 原因=${adjustment.reasonCode}",
        )
        eventPublisher.publishOrWarn(SettlementAdjustmentRequested(adjustment.adjustmentCode, payload), log)
    }

    // ================================================================================================
    // 查询与转换
    // ================================================================================================

    private fun requireAdjustment(adjustmentCode: String): PurchasePriceAdjustment =
        adjustmentRepository.findByCode(adjustmentCode)
            ?: throw BusinessException(
                BusinessException.PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND,
                "采购价差调账单不存在: $adjustmentCode",
            )

    private fun toResponse(adjustment: PurchasePriceAdjustment) = PurchasePriceAdjustmentResponse(
        id = adjustment.id,
        adjustmentCode = adjustment.adjustmentCode,
        purchaseOrderCode = adjustment.purchaseOrderCode,
        receiveOrderCode = adjustment.receiveOrderCode,
        warehouseCode = adjustment.warehouseCode,
        adjustmentType = adjustment.adjustmentType,
        snapshotMode = adjustment.snapshotMode,
        adjustSettlement = adjustment.adjustSettlement,
        currencyCode = adjustment.currencyCode,
        exchangeRate = adjustment.exchangeRate,
        totalDeltaAmount = adjustment.totalDeltaAmount,
        totalDeltaCostBase = adjustment.totalDeltaCostBase,
        reasonCode = adjustment.reasonCode,
        reasonDetail = adjustment.reasonDetail,
        status = adjustment.status,
        operatorId = adjustment.operatorId,
        postedAt = adjustment.postedAt,
        items = adjustment.items.map {
            PurchasePriceAdjustmentItemResponse(
                skuCode = it.skuCode,
                originalQty = it.originalQty,
                adjustQty = it.adjustQty,
                deltaUnitPrice = it.deltaUnitPrice,
                deltaAmount = it.deltaAmount,
                deltaCostBase = it.deltaCostBase,
            )
        },
        createdAt = adjustment.createdAt,
        updatedAt = adjustment.updatedAt,
    )

    companion object {
        private const val SETTLEMENT_ITEM_PREFIX = "SI-PPA-"
        private const val SYSTEM_OPERATOR = "SYSTEM"
        private const val REASON_CODE_MAX_LENGTH = 64
        private const val REASON_DETAIL_MAX_LENGTH = 500

        private fun invalid(message: String) =
            BusinessException(BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID, message)

        private fun statusInvalid(action: String, status: PurchasePriceAdjustmentStatus) = BusinessException(
            BusinessException.PURCHASE_COST_CHARGE_STATUS_INVALID,
            "$action，当前状态: $status",
        )
    }
}
