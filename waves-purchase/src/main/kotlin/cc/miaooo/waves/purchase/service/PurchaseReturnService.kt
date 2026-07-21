package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.PurchaseReturnSettlementRequested
import cc.miaooo.waves.common.event.SettlementItemPayload
import cc.miaooo.waves.common.enum.CounterpartyType
import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.enum.SettlementDirection
import cc.miaooo.waves.common.enum.SettlementSourceType
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.dto.ReturnItemResponse
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.entity.ReturnItem
import cc.miaooo.waves.purchase.repository.PurchaseReturnRepository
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
    private val goodsFeignClient: GoodsFeignClient,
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

        // 如果关联采购单，校验退货量 ≤ 已收量
        if (linkedPo != null) {
            request.items.forEach { item ->
                val poItem = linkedPo.items.find { it.skuCode == item.skuCode }
                    ?: throw BusinessException(
                        BusinessException.PO_NOT_FOUND,
                        "采购单项不存在: PO=${linkedPo.purchaseOrderCode}, SKU=${item.skuCode}"
                    )
                if (item.quantity > poItem.receivedQuantity) {
                    throw BusinessException(
                        BusinessException.RECEIVE_QTY_EXCEED,
                        "退货数量超过已收量: SKU=${item.skuCode}, 已收=${poItem.receivedQuantity}, 本次=${item.quantity}"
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

    fun list(pageable: Pageable): PageResponse<PurchaseReturnResponse> =
        purchaseReturnRepository.findAll(pageable).toResponse(::toResponse)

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

    fun confirm(code: String): PurchaseReturnResponse {
        val pr = findByCode(code)
            ?: throw BusinessException(BusinessException.RETURN_NOT_FOUND, "退货单不存在: $code")
        if (pr.status != PurchaseReturnStatus.SUBMITTED) {
            throw BusinessException(
                BusinessException.PO_STATUS_INVALID,
                "仅SUBMITTED状态可确认，当前状态: ${pr.status}"
            )
        }
        pr.status = PurchaseReturnStatus.RETURNED

        // 触发结算：生成供应商应付明细（负数冲抵）
        generateSettlementItem(pr)

        return toResponse(pr)
    }

    private fun generateSettlementItem(pr: PurchaseReturn) {
        try {
            val total = pr.items.fold(BigDecimal.ZERO) { acc, it ->
                acc.add(it.unitPrice.multiply(BigDecimal(it.quantity)))
            }
            if (total.compareTo(BigDecimal.ZERO) == 0) return

            val payload = SettlementItemPayload(
                itemCode = "SI-PR-${pr.returnCode}",
                direction = SettlementDirection.PAYABLE,
                counterpartyType = CounterpartyType.SUPPLIER,
                counterpartyCode = pr.supplierCode,
                sourceType = SettlementSourceType.PURCHASE_RETURN,
                sourceCode = pr.returnCode,
                amount = total.negate(),
                remark = "采购退货冲抵: PR=${pr.returnCode}",
            )
            eventPublisher.publish(PurchaseReturnSettlementRequested(pr.returnCode, payload))
        } catch (e: Exception) {
            log.warn("发布采购退货结算事件失败（不影响主流程）: PR=${pr.returnCode}, ${e.message}")
        }
    }

    fun findByCode(code: String): PurchaseReturn? {
        return purchaseReturnRepository.findByCode(code)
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
            }
        )
    }
}
