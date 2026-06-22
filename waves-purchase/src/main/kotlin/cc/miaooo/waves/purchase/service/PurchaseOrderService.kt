package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderResponse
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class PurchaseOrderService(
    private val supplierService: SupplierService,
    private val goodsFeignClient: GoodsFeignClient
) {

    private val purchaseOrderMap = ConcurrentHashMap<Long, PurchaseOrder>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreatePurchaseOrderRequest): PurchaseOrderResponse {
        if (purchaseOrderMap.values.any { it.purchaseOrderCode == request.purchaseOrderCode }) {
            throw BusinessException(
                BusinessException.PO_CODE_DUPLICATE,
                "采购单编码已存在: ${request.purchaseOrderCode}"
            )
        }

        if (supplierService.findByCode(request.supplierCode) == null) {
            throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: ${request.supplierCode}"
            )
        }

        validateSkuCodes(request.items.map { it.skuCode }.toSet())

        val po = PurchaseOrder().apply {
            id = idGenerator.getAndIncrement()
            purchaseOrderCode = request.purchaseOrderCode
            supplierCode = request.supplierCode
            status = PurchaseOrderStatus.DRAFT
            items = request.items.map {
                PurchaseOrderItem(it.skuCode, it.quantity, it.unitPrice)
            }.toMutableList()
            totalAmount = request.items.fold(BigDecimal.ZERO) { acc, item ->
                acc.add(item.unitPrice.multiply(BigDecimal(item.quantity)))
            }
        }
        purchaseOrderMap[po.id!!] = po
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

        if (supplierService.findByCode(request.supplierCode) == null) {
            throw BusinessException(
                BusinessException.SUPPLIER_NOT_FOUND,
                "供应商不存在: ${request.supplierCode}"
            )
        }

        validateSkuCodes(request.items.map { it.skuCode }.toSet())

        po.apply {
            supplierCode = request.supplierCode
            items = request.items.map {
                PurchaseOrderItem(it.skuCode, it.quantity, it.unitPrice)
            }.toMutableList()
            totalAmount = request.items.fold(BigDecimal.ZERO) { acc, item ->
                acc.add(item.unitPrice.multiply(BigDecimal(item.quantity)))
            }
        }
        return toResponse(po)
    }

    fun getByCode(code: String): PurchaseOrderResponse {
        val po = findByCode(code)
            ?: throw BusinessException(BusinessException.PO_NOT_FOUND, "采购单不存在: $code")
        return toResponse(po)
    }

    fun list(): List<PurchaseOrderResponse> {
        return purchaseOrderMap.values.map { toResponse(it) }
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
        po.status = PurchaseOrderStatus.CANCELLED
        return toResponse(po)
    }

    fun findByCode(code: String): PurchaseOrder? {
        return purchaseOrderMap.values.find { it.purchaseOrderCode == code }
    }

    fun findAll(): Collection<PurchaseOrder> = purchaseOrderMap.values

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
                    receivedQuantity = it.receivedQuantity
                )
            }
        )
    }
}
