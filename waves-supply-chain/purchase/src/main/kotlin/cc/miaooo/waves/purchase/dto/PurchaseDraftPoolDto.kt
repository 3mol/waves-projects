package cc.miaooo.waves.purchase.dto

import cc.miaooo.waves.purchase.entity.PurchaseDraftPoolStatus
import cc.miaooo.waves.purchase.entity.PurchaseDraftSourceStatus
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotEmpty
import java.math.BigDecimal
import java.time.LocalDateTime

data class PurchaseDraftPoolItemResponse(
    val skuCode: String = "",
    val demandQuantity: Int = 0,
    val plannedQuantity: Int = 0,
    val unitPrice: BigDecimal = BigDecimal.ZERO,
    val minOrderQuantity: Int = 1,
    val sourceUrl: String = "",
    val lineTotal: BigDecimal = BigDecimal.ZERO,
)

data class PurchaseDraftPoolSourceResponse(
    val sourceType: String = "SALES_ORDER",
    val sourceCode: String = "",
    val skuCode: String = "",
    val quantity: Int = 0,
    val status: PurchaseDraftSourceStatus = PurchaseDraftSourceStatus.ACTIVE,
    val createdAt: LocalDateTime = LocalDateTime.now(),
)

data class PurchaseDraftPoolResponse(
    val id: Long? = null,
    val draftCode: String = "",
    val supplierCode: String = "",
    val supplierName: String = "",
    val currencyCode: String = "CNY",
    val status: PurchaseDraftPoolStatus = PurchaseDraftPoolStatus.OPEN,
    val convertedPurchaseOrderCode: String? = null,
    val convertedAt: LocalDateTime? = null,
    val remark: String = "",
    val totalPlannedQuantity: Int = 0,
    val estimatedTotalAmount: BigDecimal = BigDecimal.ZERO,
    val items: List<PurchaseDraftPoolItemResponse> = emptyList(),
    val sources: List<PurchaseDraftPoolSourceResponse> = emptyList(),
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class PurchaseDraftPoolStatsResponse(
    val total: Long = 0,
    val byStatus: Map<String, Long> = emptyMap(),
    val stockWarnThreshold: Int = 10,
)

data class AddSkusToDraftPoolRequest(
    val sourceOrderCode: String? = null,
    @field:NotEmpty(message = "待入池 SKU 列表不能为空")
    @field:Valid
    val items: List<SkuQuoteItemRequest> = emptyList(),
)

data class DraftPoolTouchedEntry(
    val draftCode: String = "",
    val supplierCode: String = "",
    val supplierName: String = "",
    val currencyCode: String = "CNY",
    val action: String = "MERGED",
    val affectedSkuCodes: List<String> = emptyList(),
)

data class AddSkusToDraftPoolResponse(
    val drafts: List<DraftPoolTouchedEntry> = emptyList(),
    val skippedSkuCodes: List<String> = emptyList(),
    val duplicateSkippedSkuCodes: List<String> = emptyList(),
)

data class UpdateDraftPoolItemQuantityRequest(
    @field:Min(value = 1, message = "拟采购数量必须大于等于 1")
    val plannedQuantity: Int = 1,
)

data class DiscardPurchaseDraftRequest(
    val remark: String = "",
)

data class WarehouseStockSnapshotDto(
    val warehouseCode: String = "",
    val warehouseName: String = "",
    val availableQty: Int = 0,
    val lockedQty: Int = 0,
    val inTransitQty: Int = 0,
    val totalQty: Int = 0,
)

data class PurchaseDraftConfirmPreviewItemDto(
    val skuCode: String = "",
    val demandQuantity: Int = 0,
    val plannedQuantity: Int = 0,
    val effectiveQuantity: Int = 0,
    val minOrderQuantity: Int = 1,
    val belowMoq: Boolean = false,
    val unitPrice: BigDecimal = BigDecimal.ZERO,
    val matchedTier: SupplierPriceTierDto? = null,
    val lineTotal: BigDecimal = BigDecimal.ZERO,
    val sourceUrl: String = "",
    val totalAvailableQty: Int = 0,
    val totalInTransitQty: Int = 0,
    val highStockWarning: Boolean = false,
    val warehouses: List<WarehouseStockSnapshotDto> = emptyList(),
)

data class PurchaseDraftConfirmPreviewResponse(
    val draftCode: String = "",
    val supplierCode: String = "",
    val supplierName: String = "",
    val currencyCode: String = "CNY",
    val status: PurchaseDraftPoolStatus = PurchaseDraftPoolStatus.OPEN,
    val respectMoq: Boolean = true,
    val stockWarnThreshold: Int = 10,
    val hasHighStockWarning: Boolean = false,
    val highStockSkuCodes: List<String> = emptyList(),
    val estimatedTotalAmount: BigDecimal = BigDecimal.ZERO,
    val items: List<PurchaseDraftConfirmPreviewItemDto> = emptyList(),
)

data class ConfirmPurchaseDraftItemRequest(
    val skuCode: String = "",
    @field:Min(value = 1, message = "采购数量必须大于等于 1")
    val quantity: Int = 1,
)

data class ConfirmPurchaseDraftRequest(
    val respectMoq: Boolean = true,
    val confirmHighStock: Boolean = false,
    @field:Valid
    val items: List<ConfirmPurchaseDraftItemRequest> = emptyList(),
)

data class ConfirmPurchaseDraftResponse(
    val draft: PurchaseDraftPoolResponse = PurchaseDraftPoolResponse(),
    val purchaseOrder: PurchaseOrderResponse? = null,
)
