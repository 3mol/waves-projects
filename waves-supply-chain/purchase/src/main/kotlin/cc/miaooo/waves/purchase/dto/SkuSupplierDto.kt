package cc.miaooo.waves.purchase.dto

import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import java.math.BigDecimal
import java.time.LocalDateTime

data class SupplierPriceTierDto(
    val minQuantity: Int = 1,
    val maxQuantity: Int? = null,
    val price: BigDecimal = BigDecimal.ZERO,
)

data class UpsertSkuSupplierRequest(
    @field:NotBlank(message = "SKU 编码不能为空")
    val skuCode: String = "",
    @field:NotBlank(message = "供应商编码不能为空")
    val supplierCode: String = "",
    val sourcePlatform: String = "1688",
    val sourceOfferId: String = "",
    val sourceSkuId: String = "",
    val sourceUrl: String = "",
    val currencyCode: String = "CNY",
    @field:DecimalMin(value = "0", message = "采购单价不能为负数")
    val unitPrice: BigDecimal = BigDecimal.ZERO,
    val priceTiers: List<SupplierPriceTierDto> = emptyList(),
    @field:Min(value = 1, message = "最小起订量必须大于等于 1")
    val minOrderQuantity: Int = 1,
    val leadTimeDays: Int? = null,
    val shippingFee: BigDecimal? = null,
    val isDefault: Boolean = false,
    val status: Int = 1,
    val remark: String = "",
)

data class SkuSupplierResponse(
    val id: Long? = null,
    val skuCode: String = "",
    val supplierCode: String = "",
    val supplierName: String = "",
    val sourcePlatform: String = "1688",
    val sourceOfferId: String = "",
    val sourceSkuId: String = "",
    val sourceUrl: String = "",
    val currencyCode: String = "CNY",
    val unitPrice: BigDecimal = BigDecimal.ZERO,
    val priceTiers: List<SupplierPriceTierDto> = emptyList(),
    val minOrderQuantity: Int = 1,
    val leadTimeDays: Int? = null,
    val shippingFee: BigDecimal? = null,
    val isDefault: Boolean = false,
    val status: Int = 1,
    val remark: String = "",
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val updatedAt: LocalDateTime = LocalDateTime.now(),
)

data class SkuQuoteItemRequest(
    @field:NotBlank(message = "SKU 编码不能为空")
    val skuCode: String = "",
    @field:Min(value = 1, message = "采购数量必须大于等于 1")
    val quantity: Int = 1,
    val supplierCode: String? = null,
)

data class SkuQuoteBatchRequest(
    @field:NotEmpty(message = "报价明细不能为空")
    @field:Valid
    val items: List<SkuQuoteItemRequest> = emptyList(),
)

data class SkuQuoteItemResponse(
    val skuCode: String = "",
    val quantity: Int = 1,
    val effectiveQuantity: Int = 1,
    val matched: Boolean = false,
    val supplierCode: String? = null,
    val supplierName: String? = null,
    val sourcePlatform: String? = null,
    val sourceUrl: String? = null,
    val currencyCode: String = "CNY",
    val baseUnitPrice: BigDecimal? = null,
    val resolvedUnitPrice: BigDecimal? = null,
    val matchedTier: SupplierPriceTierDto? = null,
    val minOrderQuantity: Int = 1,
    val belowMoq: Boolean = false,
    val isDefault: Boolean = false,
    val shippingFee: BigDecimal? = null,
)

data class SkuQuoteBatchResponse(
    val items: List<SkuQuoteItemResponse> = emptyList(),
    val unboundSkuCodes: List<String> = emptyList(),
)

data class CreatePurchaseOrdersFromSkusRequest(
    val sourceOrderCode: String? = null,
    val respectMoq: Boolean = true,
    @field:NotEmpty(message = "采购 SKU 列表不能为空")
    @field:Valid
    val items: List<SkuQuoteItemRequest> = emptyList(),
)

data class CreatePurchaseOrdersFromSkusResponse(
    val orders: List<PurchaseOrderResponse> = emptyList(),
    val skippedSkuCodes: List<String> = emptyList(),
)
