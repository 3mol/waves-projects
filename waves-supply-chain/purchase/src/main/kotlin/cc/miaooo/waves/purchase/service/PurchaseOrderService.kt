package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderCostInput
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderResponse
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.repository.PurchaseOrderRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class PurchaseOrderService @Autowired constructor(
    private val purchaseOrderRepository: PurchaseOrderRepository,
    private val supplierService: SupplierService,
    private val goodsFeignClient: GoodsFeignClient,
    // 默认值仅为兼容既有 3 参构造（单测直接 new）：Spring 经 @Autowired 主构造器注入 Feign 实现
    private val baseFinanceClient: PurchaseBaseFinanceClient = NoOpPurchaseBaseFinanceClient,
) {

    fun create(request: CreatePurchaseOrderRequest): PurchaseOrderResponse {
        if (purchaseOrderRepository.existsByCode(request.purchaseOrderCode)) {
            throw BusinessException(
                BusinessException.PO_CODE_DUPLICATE,
                "采购单编码已存在: ${request.purchaseOrderCode}"
            )
        }

        requireSupplier(request.supplierCode)
        validateSkuCodes(request.items.map { it.skuCode }.toSet())
        // 币种/税率校验与含税换算全部通过后才构建实体，失败不会留下半成品单据
        val pricing = price(request)

        val po = PurchaseOrder().apply {
            purchaseOrderCode = request.purchaseOrderCode
            supplierCode = request.supplierCode
            status = PurchaseOrderStatus.DRAFT
        }
        pricing.applyTo(po)
        purchaseOrderRepository.save(po)
        return toResponse(po)
    }

    fun updateByCode(code: String, request: UpdatePurchaseOrderRequest): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")

        if (po.status != PurchaseOrderStatus.DRAFT) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅DRAFT状态可编辑，当前状态: ${po.status}"
            )
        }
        requireNoPostedExtraCost(po, "编辑")

        requireSupplier(request.supplierCode)
        validateSkuCodes(request.items.map { it.skuCode }.toSet())
        val pricing = price(request)

        po.supplierCode = request.supplierCode
        pricing.applyTo(po)
        return toResponse(po)
    }

    fun getByCode(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        return toResponse(po)
    }

    fun list(
        pageable: Pageable,
        statuses: List<PurchaseOrderStatus>? = null,
    ): PageResponse<PurchaseOrderResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            purchaseOrderRepository.findAll(pageable)
        } else {
            purchaseOrderRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = PurchaseOrderStatus.entries.associate {
            it.name to purchaseOrderRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun submit(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        if (po.status != PurchaseOrderStatus.DRAFT) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅DRAFT状态可提交，当前状态: ${po.status}"
            )
        }
        po.status = PurchaseOrderStatus.SUBMITTED
        return toResponse(po)
    }

    fun confirm(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        if (po.status != PurchaseOrderStatus.SUBMITTED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅SUBMITTED状态可确认，当前状态: ${po.status}"
            )
        }
        po.status = PurchaseOrderStatus.CONFIRMED
        return toResponse(po)
    }

    fun ship(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        if (po.status != PurchaseOrderStatus.CONFIRMED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅CONFIRMED状态可发运，当前状态: ${po.status}"
            )
        }
        po.status = PurchaseOrderStatus.SHIPPED
        return toResponse(po)
    }

    fun cancel(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        if (po.status != PurchaseOrderStatus.DRAFT && po.status != PurchaseOrderStatus.SUBMITTED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅DRAFT/SUBMITTED状态可取消，当前状态: ${po.status}"
            )
        }
        requireNoPostedExtraCost(po, "取消")
        po.status = PurchaseOrderStatus.CANCELLED
        return toResponse(po)
    }

    fun findByCode(code: String): PurchaseOrder? {
        return purchaseOrderRepository.findByCode(code)
    }

    fun findAll(): List<PurchaseOrder> = purchaseOrderRepository.findAll()

    /** 跨单据聚合推进后的显式落盘（#81）：ReceiveOrderService.confirm 累加已收量/推进状态后调用，
     *  显式 save 触发 @Version 乐观锁检查——多实例并发 confirm 时后提交者撞版本冲突（9001 可重试）。 */
    fun save(po: PurchaseOrder): PurchaseOrder = purchaseOrderRepository.save(po)

    /**
     * 已分摊过账附加费的采购单不可编辑或取消：整体替换行集合会丢掉已摊到行上的附加费，
     * 取消则会给一张从未履约的采购单留下孤立的应付与存货成本调整，必须先红冲相关费用单。
     */
    private fun requireNoPostedExtraCost(po: PurchaseOrder, action: String) {
        if (po.extraCostTotalBase.signum() != 0) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "采购单已分摊过账附加费用(本位币=${po.extraCostTotalBase})，不可${action}，请先红冲相关费用单: " +
                    "PO=${po.purchaseOrderCode}"
            )
        }
    }

    private fun requireSupplier(supplierCode: String) {
        if (supplierService.findByCode(supplierCode) == null) {
            throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: $supplierCode"
            )
        }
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

    /** 校验税率、锁定币种与汇率快照，并把各行录入单价换算为含税/未税金额构成。 */
    private fun price(input: PurchaseOrderCostInput): PurchaseOrderPricing {
        val taxRate = PurchaseCostCalculator.normalizeTaxRate(input.taxRate)
        if (taxRate.signum() < 0) {
            throw BusinessException(
                BusinessException.PURCHASE_PRICE_ADJUSTMENT_INVALID,
                "税率不能为负数: ${input.taxRate}"
            )
        }
        val currency = baseFinanceClient.lockCurrency(input.currencyCode, input.exchangeRate)
        val lines = input.items.map { item ->
            PricedPurchaseLine(
                skuCode = item.skuCode,
                quantity = item.quantity,
                unitPrice = item.unitPrice,
                currency = currency,
                taxed = PurchaseCostCalculator.taxLine(item.unitPrice, item.quantity, input.taxIncluded, taxRate),
            )
        }
        return PurchaseOrderPricing(currency, input.taxIncluded, taxRate, lines)
    }

    private fun toResponse(po: PurchaseOrder): PurchaseOrderResponse {
        return PurchaseOrderResponse(
            id = po.id,
            purchaseOrderCode = po.purchaseOrderCode,
            supplierCode = po.supplierCode,
            status = po.status,
            totalAmount = po.totalAmount,
            items = po.items.map {
                PurchaseOrderItemResponse(
                    skuCode = it.skuCode,
                    quantity = it.quantity,
                    unitPrice = it.unitPrice,
                    receivedQuantity = it.receivedQuantity,
                    unitPriceExclTax = it.unitPriceExclTax,
                    unitTaxAmount = it.unitTaxAmount,
                    allocatedExtraCostBase = it.allocatedExtraCostBase,
                    landedUnitCostBase = it.landedUnitCostBase,
                )
            },
            currencyCode = po.currencyCode,
            exchangeRate = po.exchangeRate,
            taxIncluded = po.taxIncluded,
            taxRate = po.taxRate,
            goodsAmountExclTax = po.goodsAmountExclTax,
            taxAmount = po.taxAmount,
            extraCostTotalBase = po.extraCostTotalBase,
            createdAt = po.createdAt,
            updatedAt = po.updatedAt,
        )
    }
}
