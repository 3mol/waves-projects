package cc.miaooo.waves.purchase.service

import cc.miaooo.waves.common.enum.PurchaseOrderStatus
import cc.miaooo.waves.purchase.dto.PurchaseSummaryAnalysis
import cc.miaooo.waves.purchase.dto.SkuPurchaseAnalysis
import cc.miaooo.waves.purchase.dto.SupplierPurchaseAnalysis
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode

@Service
@Transactional
class PurchaseAnalysisService(
    private val purchaseOrderService: PurchaseOrderService,
    private val supplierService: SupplierService
) {

    private val includedStatuses = setOf(
        PurchaseOrderStatus.CONFIRMED,
        PurchaseOrderStatus.SHIPPED,
        PurchaseOrderStatus.PARTIAL_RECEIVED,
        PurchaseOrderStatus.FULLY_RECEIVED,
        PurchaseOrderStatus.CLOSED
    )

    fun analyzeBySupplier(): List<SupplierPurchaseAnalysis> {
        val pos = purchaseOrderService.findAll().filter { it.status in includedStatuses }
        return pos.groupBy { it.supplierCode }
            .map { (supplierCode, supplierPos) ->
                val supplier = supplierService.findByCode(supplierCode)
                val totalQty = supplierPos.sumOf { po -> po.items.sumOf { it.quantity } }
                SupplierPurchaseAnalysis(
                    supplierCode = supplierCode,
                    supplierName = supplier?.name ?: "",
                    purchaseOrderCount = supplierPos.size,
                    totalAmount = supplierPos.fold(BigDecimal.ZERO) { acc, po -> acc.add(po.totalAmount) },
                    totalQuantity = totalQty
                )
            }
    }

    fun analyzeBySku(): List<SkuPurchaseAnalysis> {
        val pos = purchaseOrderService.findAll().filter { it.status in includedStatuses }
        val bySku = mutableMapOf<String, SkuAccumulator>()
        pos.forEach { po ->
            po.items.forEach { item ->
                val acc = bySku.getOrPut(item.skuCode) { SkuAccumulator() }
                acc.quantity += item.quantity
                acc.amount = acc.amount.add(item.unitPrice.multiply(BigDecimal(item.quantity)))
            }
        }
        return bySku.map { (skuCode, acc) ->
            val avg = if (acc.quantity > 0) {
                acc.amount.divide(BigDecimal(acc.quantity), 2, RoundingMode.HALF_UP)
            } else BigDecimal.ZERO
            SkuPurchaseAnalysis(
                skuCode = skuCode,
                purchaseQuantity = acc.quantity,
                totalAmount = acc.amount,
                avgUnitPrice = avg
            )
        }
    }

    fun summary(): PurchaseSummaryAnalysis {
        val pos = purchaseOrderService.findAll().filter { it.status in includedStatuses }
        val totalAmount = pos.fold(BigDecimal.ZERO) { acc, po -> acc.add(po.totalAmount) }
        val activeSuppliers = pos.map { it.supplierCode }.distinct().size
        return PurchaseSummaryAnalysis(
            totalAmount = totalAmount,
            totalPurchaseOrderCount = pos.size,
            activeSupplierCount = activeSuppliers
        )
    }

    private class SkuAccumulator {
        var quantity: Int = 0
        var amount: BigDecimal = BigDecimal.ZERO
    }
}
