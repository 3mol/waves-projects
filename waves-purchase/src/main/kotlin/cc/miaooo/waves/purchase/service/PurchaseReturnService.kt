package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseReturnStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.purchase.dto.CreatePurchaseReturnRequest
import cc.miaooo.waves.purchase.dto.PurchaseReturnResponse
import cc.miaooo.waves.purchase.dto.ReturnItemResponse
import cc.miaooo.waves.purchase.entity.PurchaseReturn
import cc.miaooo.waves.purchase.entity.ReturnItem
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class PurchaseReturnService(
    private val supplierService: SupplierService,
    private val purchaseOrderService: PurchaseOrderService,
    private val goodsFeignClient: GoodsFeignClient
) {

    private val returnMap = ConcurrentHashMap<Long, PurchaseReturn>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreatePurchaseReturnRequest): PurchaseReturnResponse {
        if (returnMap.values.any { it.returnCode == request.returnCode }) {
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
            id = idGenerator.getAndIncrement()
            returnCode = request.returnCode
            supplierCode = request.supplierCode
            purchaseOrderCode = request.purchaseOrderCode
            status = PurchaseReturnStatus.DRAFT
            items = request.items.map {
                ReturnItem(it.skuCode, it.quantity, it.unitPrice)
            }.toMutableList()
        }
        returnMap[purchaseReturn.id!!] = purchaseReturn
        return toResponse(purchaseReturn)
    }

    fun getByCode(code: String): PurchaseReturnResponse {
        val pr = findByCode(code)
            ?: throw BusinessException(BusinessException.RETURN_NOT_FOUND, "退货单不存在: $code")
        return toResponse(pr)
    }

    fun list(): List<PurchaseReturnResponse> {
        return returnMap.values.map { toResponse(it) }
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
        return toResponse(pr)
    }

    fun findByCode(code: String): PurchaseReturn? {
        return returnMap.values.find { it.returnCode == code }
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
