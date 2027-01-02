package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrderRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusRequest
import cc.miaooo.waves.purchase.dto.CreatePurchaseOrdersFromSkusResponse
import cc.miaooo.waves.purchase.dto.PurchaseOrderItemRequest
import cc.miaooo.waves.purchase.dto.PurchaseOrderResponse
import cc.miaooo.waves.purchase.entity.SkuSupplier
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 一键按默认/指定供应商从 SKU 明细（如销售订单）自动分组生成带阶梯价的采购单草稿。
 */
@Service
@Transactional
class PurchaseAutoOrderService(
    private val purchaseOrderService: PurchaseOrderService,
    private val skuSupplierService: SkuSupplierService,
) {

    private data class GroupLine(
        val skuCode: String,
        val binding: SkuSupplier,
        var totalQty: Int,
    )

    fun createFromSkus(request: CreatePurchaseOrdersFromSkusRequest): CreatePurchaseOrdersFromSkusResponse {
        val mergedInputs = LinkedHashMap<Pair<String, String?>, Int>()
        for (item in request.items) {
            val sku = item.skuCode.trim()
            if (sku.isEmpty()) continue
            val sup = item.supplierCode?.trim()?.takeIf { it.isNotEmpty() }
            val key = sku to sup
            mergedInputs[key] = (mergedInputs[key] ?: 0) + item.quantity.coerceAtLeast(1)
        }

        val skippedSkus = linkedSetOf<String>()
        val groupedBySupplier = LinkedHashMap<String, MutableMap<String, GroupLine>>()

        for ((key, qty) in mergedInputs) {
            val (skuCode, requestedSup) = key
            val binding = skuSupplierService.resolveBinding(skuCode, requestedSup)
            if (binding == null) {
                skippedSkus.add(skuCode)
                continue
            }
            val lines = groupedBySupplier.getOrPut(binding.supplierCode) { LinkedHashMap() }
            val existing = lines[skuCode]
            if (existing != null) {
                existing.totalQty += qty
            } else {
                lines[skuCode] = GroupLine(skuCode = skuCode, binding = binding, totalQty = qty)
            }
        }

        if (groupedBySupplier.isEmpty()) {
            throw BusinessException(
                BusinessException.SKU_SUPPLIER_NOT_FOUND,
                "所选 SKU 均未绑定启用中的供应商货源: ${skippedSkus.joinToString(", ")}",
            )
        }

        val stamp = LocalDateTime.now().format(CODE_TS_FORMAT)
        val rand = UUID.randomUUID().toString().replace("-", "").take(4).uppercase()
        val orders = mutableListOf<PurchaseOrderResponse>()

        groupedBySupplier.entries.forEachIndexed { idx, (supplierCode, lineMap) ->
            val firstCurrency = lineMap.values.first().binding.currencyCode.ifBlank { "CNY" }
            val poItems = lineMap.values.map { line ->
                val effectiveQty = if (request.respectMoq) {
                    maxOf(line.totalQty, line.binding.minOrderQuantity)
                } else {
                    line.totalQty
                }
                val (unitPrice, _) = skuSupplierService.resolveUnitPrice(line.binding, effectiveQty)
                PurchaseOrderItemRequest(
                    skuCode = line.skuCode,
                    quantity = effectiveQty,
                    unitPrice = unitPrice,
                )
            }
            val poCode = "PO-AUTO-$stamp-$rand-${idx + 1}"
            orders.add(
                purchaseOrderService.create(
                    CreatePurchaseOrderRequest(
                        purchaseOrderCode = poCode,
                        supplierCode = supplierCode,
                        items = poItems,
                        currencyCode = firstCurrency,
                    ),
                ),
            )
        }

        return CreatePurchaseOrdersFromSkusResponse(
            orders = orders,
            skippedSkuCodes = skippedSkus.toList(),
        )
    }

    private companion object {
        val CODE_TS_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    }
}
