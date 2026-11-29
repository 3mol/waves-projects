package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.client.GoodsFeignClient
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderResponse
import cc.miaooo.waves.purchase.dto.UpdatePurchaseOrderRequest
import cc.miaooo.waves.purchase.entity.PurchaseOrder
import cc.miaooo.waves.purchase.entity.PurchaseOrderItem
import cc.miaooo.waves.purchase.repository.PurchaseOrderRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

@Service
@Transactional
class PurchaseOrderService(
    private val purchaseOrderRepository: PurchaseOrderRepository,
    private val supplierService: SupplierService,
    private val goodsFeignClient: GoodsFeignClient
) {

    fun create(request: CreatePurchaseOrderRequest): PurchaseOrderResponse {
        if (purchaseOrderRepository.existsByCode(request.purchaseOrderCode)) {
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
