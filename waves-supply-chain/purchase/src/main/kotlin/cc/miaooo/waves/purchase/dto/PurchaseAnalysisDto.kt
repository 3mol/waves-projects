package cc.miaooo.waves.purchase.dto

import java.math.BigDecimal

data class SupplierPurchaseAnalysis(
    val supplierCode: String,
    val supplierName: String,
    val purchaseOrderCount: Int,
    val totalAmount: BigDecimal,
    val totalQuantity: Int
)

data class SkuPurchaseAnalysis(
    val skuCode: String,
    val purchaseQuantity: Int,
    val totalAmount: BigDecimal,
    val avgUnitPrice: BigDecimal
)

data class PurchaseSummaryAnalysis(
    val totalAmount: BigDecimal,
    val totalPurchaseOrderCount: Int,
    val activeSupplierCount: Int
)
