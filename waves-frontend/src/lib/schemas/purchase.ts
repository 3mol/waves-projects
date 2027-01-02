import { z } from "zod"
import {
  CounterpartyTypeSchema,
  PurchaseOrderStatusSchema,
  PurchaseReturnStatusSchema,
  ReceiveOrderStatusSchema,
  pageSchema,
} from "./common"

const BigDecimal = z.union([z.number(), z.string()])

// 采购单
export const PurchaseOrderItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    unitPrice: BigDecimal,
    receivedQuantity: z.number(),
    unitPriceExclTax: BigDecimal.optional(),
    unitTaxAmount: BigDecimal.optional(),
    allocatedExtraCostBase: BigDecimal.optional(),
    landedUnitCostBase: BigDecimal.optional(),
  })
  .strict()
export type PurchaseOrderItem = z.infer<typeof PurchaseOrderItemResponseSchema>

export const PurchaseOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    purchaseOrderCode: z.string(),
    supplierCode: z.string(),
    status: PurchaseOrderStatusSchema,
    totalAmount: BigDecimal,
    items: z.array(PurchaseOrderItemResponseSchema),
    currencyCode: z.string().optional(),
    exchangeRate: BigDecimal.optional(),
    taxIncluded: z.boolean().optional(),
    taxRate: BigDecimal.optional(),
    goodsAmountExclTax: BigDecimal.optional(),
    taxAmount: BigDecimal.optional(),
    extraCostTotalBase: BigDecimal.optional(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PurchaseOrderResponse = z.infer<typeof PurchaseOrderResponseSchema>
export const PurchaseOrderPageSchema = pageSchema(PurchaseOrderResponseSchema)

export type PurchaseOrderItemRequest = {
  skuCode: string
  quantity: number
  unitPrice: number
}

export type CreatePurchaseOrderRequest = {
  purchaseOrderCode: string
  supplierCode: string
  items: PurchaseOrderItemRequest[]
  currencyCode?: string
  exchangeRate?: number | null
  taxIncluded?: boolean
  taxRate?: number
}

export type UpdatePurchaseOrderRequest = {
  supplierCode: string
  items: PurchaseOrderItemRequest[]
  currencyCode?: string
  exchangeRate?: number | null
  taxIncluded?: boolean
  taxRate?: number
}

// 收货单
export const ReceiveOrderItemSchema = z
  .object({
    purchaseOrderCode: z.string(),
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export const ReceiveOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    receiveOrderCode: z.string(),
    supplierCode: z.string(),
    warehouseCode: z.string(),
    status: ReceiveOrderStatusSchema,
    items: z.array(ReceiveOrderItemSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ReceiveOrderResponse = z.infer<typeof ReceiveOrderResponseSchema>
export const ReceiveOrderPageSchema = pageSchema(ReceiveOrderResponseSchema)

export type ReceiveOrderItemRequest = {
  purchaseOrderCode: string
  skuCode: string
  quantity: number
}

export type CreateReceiveOrderRequest = {
  receiveOrderCode: string
  supplierCode: string
  warehouseCode: string
  items: ReceiveOrderItemRequest[]
}

// 采购退货
export const ReturnItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    unitPrice: BigDecimal,
  })
  .strict()
export type ReturnItemResponse = z.infer<typeof ReturnItemResponseSchema>

export const PurchaseReturnResponseSchema = z
  .object({
    id: z.number().nullable(),
    returnCode: z.string(),
    supplierCode: z.string(),
    purchaseOrderCode: z.string().nullable(),
    status: PurchaseReturnStatusSchema,
    items: z.array(ReturnItemResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PurchaseReturnResponse = z.infer<typeof PurchaseReturnResponseSchema>
export const PurchaseReturnPageSchema = pageSchema(PurchaseReturnResponseSchema)

export type ReturnItemRequest = {
  skuCode: string
  quantity: number
  unitPrice: number
}

export type CreatePurchaseReturnRequest = {
  returnCode: string
  supplierCode: string
  purchaseOrderCode?: string | null
  items: ReturnItemRequest[]
}

// 供应商
export const SupplierResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    contactName: z.string(),
    contactPhone: z.string(),
    address: z.string(),
    status: z.number(),
    sourcePlatform: z.string(),
    externalMemberId: z.string(),
    shopUrl: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SupplierResponse = z.infer<typeof SupplierResponseSchema>
export const SupplierPageSchema = pageSchema(SupplierResponseSchema)

export type CreateSupplierRequest = {
  code: string
  name: string
  contactName?: string
  contactPhone?: string
  address?: string
  sourcePlatform?: string
  externalMemberId?: string
  shopUrl?: string
}

export type UpdateSupplierRequest = {
  name: string
  contactName?: string
  contactPhone?: string
  address?: string
  status?: number
  sourcePlatform?: string
  externalMemberId?: string
  shopUrl?: string
}

// SKU 货源绑定（1688 采集直连采购单）
export const SupplierPriceTierSchema = z
  .object({
    minQuantity: z.number(),
    maxQuantity: z.number().nullable(),
    price: BigDecimal,
  })
  .strict()
export type SupplierPriceTier = z.infer<typeof SupplierPriceTierSchema>

export const SkuSupplierResponseSchema = z
  .object({
    id: z.number().nullable(),
    skuCode: z.string(),
    supplierCode: z.string(),
    supplierName: z.string(),
    sourcePlatform: z.string(),
    sourceOfferId: z.string(),
    sourceSkuId: z.string(),
    sourceUrl: z.string(),
    currencyCode: z.string(),
    unitPrice: BigDecimal,
    priceTiers: z.array(SupplierPriceTierSchema),
    minOrderQuantity: z.number(),
    leadTimeDays: z.number().nullable(),
    shippingFee: BigDecimal.nullable(),
    isDefault: z.boolean(),
    status: z.number(),
    remark: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SkuSupplierResponse = z.infer<typeof SkuSupplierResponseSchema>
export const SkuSupplierListSchema = z.array(SkuSupplierResponseSchema)
export const SkuSupplierPageSchema = pageSchema(SkuSupplierResponseSchema)

export type UpsertSkuSupplierRequest = {
  skuCode: string
  supplierCode: string
  sourcePlatform?: string
  sourceOfferId?: string
  sourceSkuId?: string
  sourceUrl?: string
  currencyCode?: string
  unitPrice: number
  priceTiers?: { minQuantity: number; maxQuantity: number | null; price: number }[]
  minOrderQuantity?: number
  leadTimeDays?: number | null
  shippingFee?: number | null
  isDefault?: boolean
  status?: number
  remark?: string
}

export type SkuQuoteItemRequest = {
  skuCode: string
  quantity: number
  supplierCode?: string | null
}

export const SkuQuoteItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    effectiveQuantity: z.number(),
    matched: z.boolean(),
    supplierCode: z.string().nullable(),
    supplierName: z.string().nullable(),
    sourcePlatform: z.string().nullable(),
    sourceUrl: z.string().nullable(),
    currencyCode: z.string(),
    baseUnitPrice: BigDecimal.nullable(),
    resolvedUnitPrice: BigDecimal.nullable(),
    matchedTier: SupplierPriceTierSchema.nullable(),
    minOrderQuantity: z.number(),
    belowMoq: z.boolean(),
    isDefault: z.boolean(),
    shippingFee: BigDecimal.nullable(),
  })
  .strict()
export type SkuQuoteItemResponse = z.infer<typeof SkuQuoteItemResponseSchema>

export const SkuQuoteBatchResponseSchema = z
  .object({
    items: z.array(SkuQuoteItemResponseSchema),
    unboundSkuCodes: z.array(z.string()),
  })
  .strict()
export type SkuQuoteBatchResponse = z.infer<typeof SkuQuoteBatchResponseSchema>

export type CreatePurchaseOrdersFromSkusRequest = {
  sourceOrderCode?: string | null
  respectMoq?: boolean
  items: SkuQuoteItemRequest[]
}

export const CreatePurchaseOrdersFromSkusResponseSchema = z
  .object({
    orders: z.array(PurchaseOrderResponseSchema),
    skippedSkuCodes: z.array(z.string()),
  })
  .strict()
export type CreatePurchaseOrdersFromSkusResponse = z.infer<
  typeof CreatePurchaseOrdersFromSkusResponseSchema
>

// 采购草稿池（自动合单 + 全仓可用库存告警确认）
export const PurchaseDraftPoolStatusSchema = z.enum(["OPEN", "CONVERTED", "DISCARDED"])
export type PurchaseDraftPoolStatus = z.infer<typeof PurchaseDraftPoolStatusSchema>

export const PurchaseDraftSourceStatusSchema = z.enum(["ACTIVE", "CANCELLED"])
export type PurchaseDraftSourceStatus = z.infer<typeof PurchaseDraftSourceStatusSchema>

export const PurchaseDraftPoolItemResponseSchema = z
  .object({
    skuCode: z.string(),
    demandQuantity: z.number(),
    plannedQuantity: z.number(),
    unitPrice: BigDecimal,
    minOrderQuantity: z.number(),
    sourceUrl: z.string(),
    lineTotal: BigDecimal,
  })
  .strict()
export type PurchaseDraftPoolItemResponse = z.infer<typeof PurchaseDraftPoolItemResponseSchema>

export const PurchaseDraftPoolSourceResponseSchema = z
  .object({
    sourceType: z.string(),
    sourceCode: z.string(),
    skuCode: z.string(),
    quantity: z.number(),
    status: PurchaseDraftSourceStatusSchema,
    createdAt: z.string(),
  })
  .strict()
export type PurchaseDraftPoolSourceResponse = z.infer<typeof PurchaseDraftPoolSourceResponseSchema>

export const PurchaseDraftPoolResponseSchema = z
  .object({
    id: z.number().nullable(),
    draftCode: z.string(),
    supplierCode: z.string(),
    supplierName: z.string(),
    currencyCode: z.string(),
    status: PurchaseDraftPoolStatusSchema,
    convertedPurchaseOrderCode: z.string().nullable(),
    convertedAt: z.string().nullable(),
    remark: z.string(),
    totalPlannedQuantity: z.number(),
    estimatedTotalAmount: BigDecimal,
    items: z.array(PurchaseDraftPoolItemResponseSchema),
    sources: z.array(PurchaseDraftPoolSourceResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PurchaseDraftPoolResponse = z.infer<typeof PurchaseDraftPoolResponseSchema>
export const PurchaseDraftPoolPageSchema = pageSchema(PurchaseDraftPoolResponseSchema)

export const PurchaseDraftPoolStatsResponseSchema = z
  .object({
    total: z.number(),
    byStatus: z.record(z.number()),
    stockWarnThreshold: z.number(),
  })
  .strict()
export type PurchaseDraftPoolStatsResponse = z.infer<typeof PurchaseDraftPoolStatsResponseSchema>

export type AddSkusToDraftPoolRequest = {
  sourceOrderCode?: string | null
  items: SkuQuoteItemRequest[]
}

export const DraftPoolTouchedEntrySchema = z
  .object({
    draftCode: z.string(),
    supplierCode: z.string(),
    supplierName: z.string(),
    currencyCode: z.string(),
    action: z.string(),
    affectedSkuCodes: z.array(z.string()),
  })
  .strict()
export type DraftPoolTouchedEntry = z.infer<typeof DraftPoolTouchedEntrySchema>

export const AddSkusToDraftPoolResponseSchema = z
  .object({
    drafts: z.array(DraftPoolTouchedEntrySchema),
    skippedSkuCodes: z.array(z.string()),
    duplicateSkippedSkuCodes: z.array(z.string()),
  })
  .strict()
export type AddSkusToDraftPoolResponse = z.infer<typeof AddSkusToDraftPoolResponseSchema>

export const WarehouseStockSnapshotSchema = z
  .object({
    warehouseCode: z.string(),
    warehouseName: z.string(),
    availableQty: z.number(),
    lockedQty: z.number(),
    inTransitQty: z.number(),
    totalQty: z.number(),
  })
  .strict()
export type WarehouseStockSnapshot = z.infer<typeof WarehouseStockSnapshotSchema>

export const PurchaseDraftConfirmPreviewItemSchema = z
  .object({
    skuCode: z.string(),
    demandQuantity: z.number(),
    plannedQuantity: z.number(),
    effectiveQuantity: z.number(),
    minOrderQuantity: z.number(),
    belowMoq: z.boolean(),
    unitPrice: BigDecimal,
    matchedTier: SupplierPriceTierSchema.nullable(),
    lineTotal: BigDecimal,
    sourceUrl: z.string(),
    totalAvailableQty: z.number(),
    totalInTransitQty: z.number(),
    highStockWarning: z.boolean(),
    warehouses: z.array(WarehouseStockSnapshotSchema),
  })
  .strict()
export type PurchaseDraftConfirmPreviewItem = z.infer<typeof PurchaseDraftConfirmPreviewItemSchema>

export const PurchaseDraftConfirmPreviewResponseSchema = z
  .object({
    draftCode: z.string(),
    supplierCode: z.string(),
    supplierName: z.string(),
    currencyCode: z.string(),
    status: PurchaseDraftPoolStatusSchema,
    respectMoq: z.boolean(),
    stockWarnThreshold: z.number(),
    hasHighStockWarning: z.boolean(),
    highStockSkuCodes: z.array(z.string()),
    estimatedTotalAmount: BigDecimal,
    items: z.array(PurchaseDraftConfirmPreviewItemSchema),
  })
  .strict()
export type PurchaseDraftConfirmPreviewResponse = z.infer<
  typeof PurchaseDraftConfirmPreviewResponseSchema
>

export type ConfirmPurchaseDraftRequest = {
  respectMoq?: boolean
  confirmHighStock?: boolean
  items?: { skuCode: string; quantity: number }[]
}

export const ConfirmPurchaseDraftResponseSchema = z
  .object({
    draft: PurchaseDraftPoolResponseSchema,
    purchaseOrder: PurchaseOrderResponseSchema.nullable(),
  })
  .strict()
export type ConfirmPurchaseDraftResponse = z.infer<typeof ConfirmPurchaseDraftResponseSchema>

// 采购分析
export const SupplierPurchaseAnalysisSchema = z
  .object({
    supplierCode: z.string(),
    supplierName: z.string(),
    purchaseOrderCount: z.number(),
    totalAmount: BigDecimal,
    totalQuantity: z.number(),
  })
  .strict()
export type SupplierPurchaseAnalysis = z.infer<typeof SupplierPurchaseAnalysisSchema>
export const SupplierPurchaseAnalysisListSchema = z.array(SupplierPurchaseAnalysisSchema)

export const SkuPurchaseAnalysisSchema = z
  .object({
    skuCode: z.string(),
    purchaseQuantity: z.number(),
    totalAmount: BigDecimal,
    avgUnitPrice: BigDecimal,
  })
  .strict()
export type SkuPurchaseAnalysis = z.infer<typeof SkuPurchaseAnalysisSchema>
export const SkuPurchaseAnalysisListSchema = z.array(SkuPurchaseAnalysisSchema)

export const PurchaseSummaryAnalysisSchema = z
  .object({
    totalAmount: BigDecimal,
    totalPurchaseOrderCount: z.number(),
    activeSupplierCount: z.number(),
  })
  .strict()
export type PurchaseSummaryAnalysis = z.infer<typeof PurchaseSummaryAnalysisSchema>

// 阶段 3 第 3 站：采购附加费用与价差调账
export const CostAllocationMethodSchema = z.enum(["BY_AMOUNT", "BY_QUANTITY", "BY_WEIGHT"])
export type CostAllocationMethod = z.infer<typeof CostAllocationMethodSchema>
export const CostAllocationMethodLabels: Record<CostAllocationMethod, string> = {
  BY_AMOUNT: "按未税货款分摊",
  BY_QUANTITY: "按数量分摊",
  BY_WEIGHT: "按自定义权重分摊",
}

export const PurchaseCostChargeStatusSchema = z.enum(["DRAFT", "POSTED", "REVERSED"])
export type PurchaseCostChargeStatus = z.infer<typeof PurchaseCostChargeStatusSchema>
export const PurchaseCostChargeStatusLabels: Record<PurchaseCostChargeStatus, string> = {
  DRAFT: "草稿",
  POSTED: "已过账",
  REVERSED: "已红冲",
}

export const PurchasePriceAdjustmentStatusSchema = z.enum(["DRAFT", "POSTED", "CANCELLED"])
export type PurchasePriceAdjustmentStatus = z.infer<typeof PurchasePriceAdjustmentStatusSchema>
export const PurchasePriceAdjustmentStatusLabels: Record<PurchasePriceAdjustmentStatus, string> = {
  DRAFT: "草稿",
  POSTED: "已过账",
  CANCELLED: "已取消",
}

export const PurchaseCostChargeAllocationResponseSchema = z
  .object({
    skuCode: z.string(),
    weightBasis: BigDecimal,
    allocatedAmountBase: BigDecimal,
  })
  .strict()
export type PurchaseCostChargeAllocation = z.infer<
  typeof PurchaseCostChargeAllocationResponseSchema
>

export const PurchaseCostChargeResponseSchema = z
  .object({
    id: z.number().nullable(),
    chargeCode: z.string(),
    purchaseOrderCode: z.string(),
    receiveOrderCode: z.string().nullable(),
    costItemType: z.string(),
    allocationMethod: CostAllocationMethodSchema,
    capitalizable: z.boolean(),
    currencyCode: z.string(),
    exchangeRate: BigDecimal,
    amount: BigDecimal,
    amountBase: BigDecimal,
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    generateSettlement: z.boolean(),
    status: PurchaseCostChargeStatusSchema,
    reversedChargeCode: z.string().nullable(),
    reason: z.string().nullable(),
    operatorId: z.string().nullable(),
    postedAt: z.string().nullable(),
    allocations: z.array(PurchaseCostChargeAllocationResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PurchaseCostChargeResponse = z.infer<typeof PurchaseCostChargeResponseSchema>
export const PurchaseCostChargePageSchema = pageSchema(PurchaseCostChargeResponseSchema)

export const PurchaseCostChargeAllocationPreviewResponseSchema = z
  .object({
    purchaseOrderCode: z.string(),
    receiveOrderCode: z.string().nullable(),
    allocationMethod: CostAllocationMethodSchema,
    currencyCode: z.string(),
    exchangeRate: BigDecimal,
    amount: BigDecimal,
    amountBase: BigDecimal,
    totalWeightBasis: BigDecimal,
    allocations: z.array(PurchaseCostChargeAllocationResponseSchema),
  })
  .strict()
export type PurchaseCostChargeAllocationPreviewResponse = z.infer<
  typeof PurchaseCostChargeAllocationPreviewResponseSchema
>

export type CostAllocationWeightRequest = {
  skuCode: string
  weight: number
}

export type PreviewPurchaseCostChargeRequest = {
  purchaseOrderCode: string
  receiveOrderCode?: string | null
  allocationMethod: CostAllocationMethod
  amount: number
  currencyCode?: string
  exchangeRate?: number | null
  weights?: CostAllocationWeightRequest[]
}

export type CreatePurchaseCostChargeRequest = {
  chargeCode: string
  purchaseOrderCode: string
  receiveOrderCode?: string | null
  costItemType: string
  allocationMethod: CostAllocationMethod
  capitalizable?: boolean
  currencyCode?: string
  exchangeRate?: number | null
  amount: number
  counterpartyType: "SUPPLIER" | "LOGISTICS"
  counterpartyCode: string
  generateSettlement?: boolean
  reason?: string | null
  weights?: CostAllocationWeightRequest[]
}

export type ReversePurchaseCostChargeRequest = {
  reason: string
}

export const PurchaseCostAdjustmentTypeSchema = z.enum([
  "RED_REVERSAL",
  "BLUE_DEDUCTION",
  "BLUE_SUPPLEMENT",
  "MANUAL_REVALUATION",
])
export const PurchaseCostAdjustmentModeSchema = z.enum([
  "PROSPECTIVE_CURRENT",
  "RETROACTIVE_REPLAY",
])

export const PurchasePriceAdjustmentItemResponseSchema = z
  .object({
    skuCode: z.string(),
    originalQty: z.number(),
    adjustQty: z.number(),
    deltaUnitPrice: BigDecimal.nullable(),
    deltaAmount: BigDecimal,
    deltaCostBase: BigDecimal,
  })
  .strict()
export type PurchasePriceAdjustmentItemResponse = z.infer<
  typeof PurchasePriceAdjustmentItemResponseSchema
>

export const PurchasePriceAdjustmentResponseSchema = z
  .object({
    id: z.number().nullable(),
    adjustmentCode: z.string(),
    purchaseOrderCode: z.string(),
    receiveOrderCode: z.string(),
    warehouseCode: z.string(),
    adjustmentType: PurchaseCostAdjustmentTypeSchema,
    snapshotMode: PurchaseCostAdjustmentModeSchema,
    adjustSettlement: z.boolean(),
    currencyCode: z.string(),
    exchangeRate: BigDecimal,
    totalDeltaAmount: BigDecimal,
    totalDeltaCostBase: BigDecimal,
    reasonCode: z.string(),
    reasonDetail: z.string(),
    status: PurchasePriceAdjustmentStatusSchema,
    operatorId: z.string().nullable(),
    postedAt: z.string().nullable(),
    items: z.array(PurchasePriceAdjustmentItemResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PurchasePriceAdjustmentResponse = z.infer<typeof PurchasePriceAdjustmentResponseSchema>
export const PurchasePriceAdjustmentPageSchema = pageSchema(PurchasePriceAdjustmentResponseSchema)

export type PurchasePriceAdjustmentItemRequest = {
  skuCode: string
  adjustQty?: number
  deltaUnitPrice?: number | null
  deltaAmount: number
  deltaCostBase: number
}

export type CreatePurchasePriceAdjustmentRequest = {
  adjustmentCode: string
  receiveOrderCode: string
  adjustmentType: "RED_REVERSAL" | "BLUE_DEDUCTION" | "BLUE_SUPPLEMENT"
  snapshotMode?: "PROSPECTIVE_CURRENT" | "RETROACTIVE_REPLAY"
  adjustSettlement?: boolean
  reasonCode: string
  reasonDetail: string
  items: PurchasePriceAdjustmentItemRequest[]
}
