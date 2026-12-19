package cc.miaooo.waves.test.common

import cc.miaooo.waves.common.dto.PageResponse

/** Local response DTOs. Only fields the tests actually assert on. */

data class CategoryResponse(
    val id: Long? = null,
    val code: String = "",
    val name: String = ""
)

data class AttributeDefResponse(
    val id: Long? = null,
    val code: String = "",
    val name: String = "",
    val valueType: String = "",
    val unit: String = "",
    val options: List<String> = emptyList()
)

data class AttributeGroupItemResponse(
    val attributeCode: String = "",
    val attributeName: String = "",
    val valueType: String = "",
    val unit: String = "",
    val options: List<String> = emptyList(),
    val required: Boolean = false
)

data class AttributeGroupResponse(
    val id: Long? = null,
    val groupCode: String = "",
    val name: String = "",
    val items: List<AttributeGroupItemResponse> = emptyList()
)

data class AttributeTripleResponse(
    val code: String = "",
    val name: String = "",
    val value: String = "",
    val unit: String = "",
    val valueType: String = ""
)

data class ResolvedAttributeResponse(
    val code: String = "",
    val name: String = "",
    val valueType: String = "",
    val unit: String = "",
    val options: List<String> = emptyList(),
    val required: Boolean = false
)

data class SkuSummaryResponse(
    val id: Long? = null,
    val skuCode: String = "",
    val name: String = "",
    val type: String = "",
    val price: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: Int = 0
)

data class SpuResponse(
    val id: Long? = null,
    val spuCode: String = "",
    val name: String = "",
    val categoryCode: String = "",
    val brand: String = "",
    val attributeGroupCodes: List<String> = emptyList(),
    val resolvedAttributes: List<ResolvedAttributeResponse> = emptyList()
)

data class SpuDetailResponse(
    val id: Long? = null,
    val spuCode: String = "",
    val name: String = "",
    val categoryCode: String = "",
    val brand: String = "",
    val resolvedAttributes: List<ResolvedAttributeResponse> = emptyList(),
    val skus: List<SkuSummaryResponse> = emptyList()
)

data class BundleComponentResponse(
    val componentSkuId: Long = 0,
    val componentSkuCode: String = "",
    val componentSkuName: String = "",
    val quantity: Int = 0
)

data class SkuResponse(
    val id: Long? = null,
    val spuCode: String = "",
    val skuCode: String = "",
    val name: String = "",
    val type: String = "",
    val price: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: Int = 0,
    val attributes: List<AttributeTripleResponse> = emptyList(),
    val components: List<BundleComponentResponse>? = null
)

data class GoodsResponse(
    val id: Long? = null,
    val shopCode: String = "",
    val platformSku: String = "",
    val relatedSkuCode: String? = null,
    val relatedSkuName: String? = null,
    val salesId: String = "",
    val name: String = "",
    val salesStatus: String = "",
    val salesPlatform: String = "",
    val productAttributes: List<AttributeTripleResponse> = emptyList(),
    val platformAttributes: List<AttributeTripleResponse> = emptyList()
)

data class InventoryResponse(
    val id: Long? = null,
    val warehouseCode: String = "",
    val skuCode: String = "",
    val availableQty: Int = 0,
    val lockedQty: Int = 0,
    val inTransitQty: Int = 0,
    val unavailableQty: Int = 0
)

data class InventoryTransactionResponse(
    val id: Long? = null,
    val warehouseCode: String = "",
    val skuCode: String = "",
    val txType: String = "",
    val qtyType: String = "",
    val quantity: Int = 0,
    val balanceBefore: Int = 0,
    val balanceAfter: Int = 0,
    val referenceCode: String = "",
    val referenceType: String = ""
)

data class OutboundOrderResponse(
    val id: Long? = null,
    val outboundOrderCode: String = "",
    val status: String = "",
    val sourceType: String = ""
)

data class InboundOrderResponse(
    val id: Long? = null,
    val inboundOrderCode: String = "",
    val status: String = ""
)

data class PurchaseOrderResponse(
    val id: Long? = null,
    val purchaseOrderCode: String = "",
    val supplierCode: String = "",
    val status: String = "",
    val items: List<PurchaseOrderItemResponse> = emptyList()
)

data class PurchaseOrderItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0,
    val receivedQuantity: Int = 0
)

data class ReceiveOrderResponse(
    val id: Long? = null,
    val receiveOrderCode: String = "",
    val status: String = ""
)

data class SalesOrderResponse(
    val id: Long? = null,
    val salesOrderCode: String = "",
    val platformOrderNo: String = "",
    val shopCode: String = "",
    val salesPlatform: String = "",
    val status: String = "",
    val totalAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val items: List<SalesOrderItemResponse> = emptyList()
)

data class SalesOrderItemResponse(
    val platformSku: String = "",
    val productSku: String = "",
    val quantity: Int = 0,
    val unitPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO
)

data class FulfillmentOrderResponse(
    val id: Long? = null,
    val fulfillmentOrderCode: String = "",
    val salesOrderCode: String = "",
    val warehouseCode: String = "",
    val outboundOrderCode: String? = null,
    val status: String = "",
    val items: List<FulfillmentItemResponse> = emptyList(),
    val packages: List<PackageResponse> = emptyList()
)

data class FulfillmentItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0
)

data class PackageResponse(
    val id: Long? = null,
    val packageCode: String = "",
    val fulfillmentOrderCode: String = "",
    val weight: java.math.BigDecimal? = null,
    val shipmentCode: String? = null,
    val status: String = "",
    val items: List<PackageItemResponse> = emptyList()
)

data class PackageItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0
)

data class LogisticsChannelResponse(
    val id: Long? = null,
    val code: String = "",
    val name: String = "",
    val carrier: String = "",
    val type: String = "",
    val supportedLogisticsAttributes: List<String> = emptyList(),
    val enabled: Boolean = true
)

data class FreightTemplateResponse(
    val id: Long? = null,
    val code: String = "",
    val channelCode: String = "",
    val destinationZone: String = "",
    val firstWeight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val firstWeightPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val additionalWeight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val additionalWeightPrice: java.math.BigDecimal = java.math.BigDecimal.ZERO
)

data class ShipmentResponse(
    val id: Long? = null,
    val shipmentCode: String = "",
    val packageCode: String = "",
    val channelCode: String = "",
    val trackingNo: String = "",
    val status: String = "",
    val freight: java.math.BigDecimal? = null,
    val destinationCountry: String = "",
    val destinationZone: String = "",
    val weight: java.math.BigDecimal? = null,
    val logisticsAttributes: List<String> = emptyList(),
    val events: List<ShipmentEventResponse> = emptyList()
)

data class ShipmentEventResponse(
    val id: Long = 0,
    val shipmentCode: String = "",
    val eventTime: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    val location: String = "",
    val description: String = "",
    val statusCode: String? = null
)

data class FreightResponse(
    val channelCode: String = "",
    val destinationZone: String = "",
    val weight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val freight: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val templateCode: String = ""
)

data class SettlementItemResponse(
    val id: Long? = null,
    val itemCode: String = "",
    val direction: String = "PAYABLE",
    val counterpartyType: String = "SUPPLIER",
    val counterpartyCode: String = "",
    val sourceType: String = "",
    val sourceCode: String = "",
    val amount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val quantity: java.math.BigDecimal? = null,
    val unitPrice: java.math.BigDecimal? = null,
    val remark: String? = null,
    val settlementOrderCode: String? = null,
    val billedAt: java.time.LocalDateTime = java.time.LocalDateTime.now()
)

data class PaymentResponse(
    val id: Long? = null,
    val paymentCode: String = "",
    val settlementOrderCode: String = "",
    val direction: String = "PAYMENT",
    val amount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val paidAt: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    val channel: String = "BANK_TRANSFER",
    val voucherNo: String? = null,
    val remark: String? = null,
    val createdAt: java.time.LocalDateTime = java.time.LocalDateTime.now()
)

data class SettlementOrderResponse(
    val id: Long? = null,
    val settlementOrderCode: String = "",
    val direction: String = "PAYABLE",
    val counterpartyType: String = "SUPPLIER",
    val counterpartyCode: String = "",
    val counterpartyName: String = "",
    val periodStart: java.time.LocalDate = java.time.LocalDate.now(),
    val periodEnd: java.time.LocalDate = java.time.LocalDate.now(),
    val totalAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val paidAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: String = "DRAFT",
    val items: List<SettlementItemResponse> = emptyList(),
    val payments: List<PaymentResponse> = emptyList(),
    val remark: String? = null,
    val createdAt: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    val confirmedAt: java.time.LocalDateTime? = null,
    val reconciledAt: java.time.LocalDateTime? = null,
    val closedAt: java.time.LocalDateTime? = null
)

data class TransferOrderResponse(
    val id: Long? = null,
    val transferOrderCode: String = "",
    val fromWarehouseCode: String = "",
    val toWarehouseCode: String = "",
    val status: String = "DRAFT",
    val transferPlanCode: String? = null,
    val fulfillmentCode: String? = null,
    val outboundOrderCode: String? = null,
    val remark: String? = null,
    val items: List<TransferItemResponse> = emptyList(),
    val boxes: List<TransferBoxResponse> = emptyList()
)

data class TransferItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0,
    val dispatchedQuantity: Int = 0,
    val cancelledQuantity: Int = 0,
    val deliveredQuantity: Int = 0
)

data class TransferBoxResponse(
    val id: Long? = null,
    val boxCode: String = "",
    val transferOrderCode: String = "",
    val status: String = "CREATED",
    val shipmentCode: String? = null,
    val items: List<TransferBoxItemResponse> = emptyList()
)

data class TransferBoxItemResponse(
    val skuCode: String = "",
    val quantity: Int = 0
)

data class DispatchResponse(
    val shipmentCode: String = "",
    val trackingNo: String = ""
)

data class ImportQuotaBatchResultResponse(
    val transferPlanCode: String = "",
    val importTaskCode: String = "",
    val succeeded: Boolean = false,
    val code: Int? = null,
    val message: String? = null
)

data class CentralInventoryDto(
    val skuCode: String = "",
    val scopeKey: String = "",
    val centralAvailableQty: Int = 0,
    val totalLockedQty: Int = 0,
    val totalInTransitQty: Int = 0,
    val totalUnavailableQty: Int = 0,
)

data class LogicalInventoryDto(
    val id: Long? = null,
    val shopCode: String = "",
    val skuCode: String = "",
    val scopeKey: String = "",
    val logicalMode: String = "DISABLED",
    val centralQty: Int = 0,
    val allocatedQty: Int = 0,
    val ratioNormalized: Boolean = false,
    val calcVersion: Long = 0L,
)

data class LogicalInventoryFlowDto(
    val id: Long? = null,
    val shopCode: String = "",
    val skuCode: String = "",
    val scopeKey: String = "",
    val qtyBefore: Int = 0,
    val qtyAfter: Int = 0,
    val delta: Int = 0,
    val triggerReason: String = "",
    val referenceCode: String? = null,
)

data class SellableInventorySnapshotDto(
    val id: Long? = null,
    val shopCode: String = "",
    val platformSku: String = "",
    val skuCode: String = "",
    val salesPlatform: String = "",
    val sellableSource: String = "",
    val scopeKey: String = "",
    val baseQty: Int = 0,
    val safetyStock: Int = 0,
    val sellableQty: Int = 0,
    val lastDispatchedQty: Int? = null,
    val reportVersion: Long = 0L,
)

data class SellableInventoryQueryDto(
    val snapshots: PageResponse<SellableInventorySnapshotDto> = PageResponse(emptyList(), 0, 0, 20),
)

data class ChannelReconcileDto(
    val triggeredSkus: Int = 0,
    val recalculatedSkus: Int = 0,
    val dispatchedReports: Int = 0,
    val skippedReports: Int = 0,
    val failedSkus: List<String> = emptyList(),
)

data class InventoryReportStateDto(
    val id: Long? = null,
    val shopCode: String = "",
    val platformSku: String = "",
    val salesPlatform: String = "",
    val skuCode: String = "",
    val lastAppliedVersion: Long = 0L,
    val lastReportedQty: Int? = null,
    val lastStatus: String = "",
    val lastExternalRequestId: String? = null,
)

data class InventoryReportRecordDto(
    val id: Long? = null,
    val reportRequestId: String = "",
    val shopCode: String = "",
    val platformSku: String = "",
    val skuCode: String = "",
    val sellableQty: Int = 0,
    val reportVersion: Long = 0L,
    val forceReport: Boolean = false,
    val status: String = "",
    val adapterName: String = "",
)

data class MockPlatformStockDto(
    val shopCode: String = "",
    val platformSku: String = "",
    val skuCode: String = "",
    val salesPlatform: String = "",
    val sellableQty: Int = 0,
    val reportVersion: Long = 0L,
    val externalRequestId: String = "",
)

// ---- 阶段 3 第 3 站：财务成本与结算增强 DTO ----

data class ExchangeRateDto(
    val id: Long? = null,
    val fromCurrency: String = "",
    val toCurrency: String = "",
    val rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
    val effectiveDate: String = "",
    val source: String = "",
    val status: Int = 1,
)

data class ResolvedExchangeRateDto(
    val fromCurrency: String = "",
    val toCurrency: String = "",
    val rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
    val effectiveDate: String = "",
    val asOfDate: String = "",
    val inverted: Boolean = false,
    val source: String = "",
)

data class PurchaseCostChargeDto(
    val chargeCode: String = "",
    val purchaseOrderCode: String = "",
    val costItemType: String = "",
    val allocationMethod: String = "",
    val capitalizable: Boolean = true,
    val currencyCode: String = "CNY",
    val exchangeRate: java.math.BigDecimal = java.math.BigDecimal.ONE,
    val amount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val amountBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: String = "",
)

data class PurchasePriceAdjustmentDto(
    val adjustmentCode: String = "",
    val purchaseOrderCode: String = "",
    val receiveOrderCode: String = "",
    val warehouseCode: String = "",
    val adjustmentType: String = "",
    val snapshotMode: String = "",
    val totalDeltaAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val totalDeltaCostBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: String = "",
)

data class InventoryCostSnapshotDto(
    val warehouseCode: String = "",
    val skuCode: String = "",
    val onHandQty: Int = 0,
    val totalCostBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val movingAvgUnitCost: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val lastLedgerSeq: Long = 0L,
    val snapshotVersion: Long = 0L,
    val projectionEpoch: Int = 1,
)

data class InventoryCostLedgerDto(
    val id: Long? = null,
    val ledgerCode: String = "",
    val warehouseCode: String = "",
    val skuCode: String = "",
    val ledgerSeq: Long = 0L,
    val periodKey: String = "",
    val entryType: String = "",
    val sourceDocType: String = "",
    val sourceDocCode: String = "",
    val qtyDelta: Int = 0,
    val costDeltaBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val unitCostApplied: java.math.BigDecimal = java.math.BigDecimal.ZERO,
)

data class AuditChainVerificationDto(
    val warehouseCode: String = "",
    val skuCode: String = "",
    val valid: Boolean = false,
    val recordCount: Int = 0,
    val brokenAtAuditCode: String? = null,
)

data class CostAdjustmentExecutionDto(
    val dryRun: Boolean = false,
    val adjustmentCode: String = "",
    val warehouseCode: String = "",
    val skuCode: String = "",
    val adjustmentType: String = "",
    val adjustmentMode: String = "",
    val absorbedCostBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val newProjectionEpoch: Int? = null,
)

data class CreditTermDto(
    val termCode: String = "",
    val counterpartyType: String = "",
    val counterpartyCode: String = "",
    val termType: String = "",
    val netDays: Int = 0,
    val defaultCurrency: String = "CNY",
    val status: Int = 1,
)

data class AgingAnalysisDto(
    val asOfDate: String = "",
    val totalCount: Int = 0,
    val totalUnpaidAmountBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
)

data class ReconciliationDiscrepancyDto(
    val discrepancyCode: String = "",
    val discrepancyType: String = "",
    val systemAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val counterpartyAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val diffAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val resolution: String? = null,
    val generatedItemCode: String? = null,
)

data class ReconciliationStatementDto(
    val statementCode: String = "",
    val settlementOrderCode: String = "",
    val currencyCode: String = "CNY",
    val systemAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val counterpartyAmount: java.math.BigDecimal? = null,
    val discrepancyAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: String = "",
    val discrepancies: List<ReconciliationDiscrepancyDto> = emptyList(),
)

data class FinanceSettlementOrderDto(
    val settlementOrderCode: String = "",
    val direction: String = "PAYABLE",
    val currencyCode: String = "CNY",
    val exchangeRate: java.math.BigDecimal = java.math.BigDecimal.ONE,
    val totalAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val totalAmountBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val paidAmount: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val fxGainLossBase: java.math.BigDecimal = java.math.BigDecimal.ZERO,
    val status: String = "DRAFT",
)

data class TaskExportDto(
    val taskCode: String = "",
    val category: String = "",
    val type: String = "",
    val status: String = "",
)
