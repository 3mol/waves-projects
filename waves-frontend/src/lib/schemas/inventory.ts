import { z } from "zod"
import {
  InboundOrderStatusSchema,
  InboundSourceTypeSchema,
  InventoryQtyTypeSchema,
  InventoryTxTypeSchema,
  OutboundOrderStatusSchema,
  OutboundSourceTypeSchema,
  SalesPlatformSchema,
  WarehouseTypeSchema,
  pageSchema,
} from "./common"

export const WarehouseResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    address: z.string(),
    type: WarehouseTypeSchema,
    status: z.number(),
    countryCode: z.string().nullable().optional(),
    regionCode: z.string().nullable().optional(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type WarehouseResponse = z.infer<typeof WarehouseResponseSchema>

export type CreateWarehouseRequest = {
  code: string
  name: string
  address: string
  type: z.infer<typeof WarehouseTypeSchema>
  countryCode?: string | null
  regionCode?: string | null
}

export type UpdateWarehouseRequest = {
  name: string
  address: string
  type: z.infer<typeof WarehouseTypeSchema>
  status: number
  countryCode?: string | null
  regionCode?: string | null
}

export const LogicalStockModeSchema = z.enum(["DISABLED", "EXCLUSIVE", "SHARED_POOL"])
export type LogicalStockMode = z.infer<typeof LogicalStockModeSchema>

export const SellableStockSourceSchema = z.enum(["CENTRAL", "LOGICAL"])
export type SellableStockSource = z.infer<typeof SellableStockSourceSchema>

export const ShopInventoryRuleResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    logicalStockMode: LogicalStockModeSchema,
    shareRatio: z.number(),
    sellableSource: SellableStockSourceSchema,
    warehouseRegions: z.array(z.string()),
    warehouseCodes: z.array(z.string()),
    safetyStock: z.number(),
    reportEnabled: z.boolean(),
    configured: z.boolean(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ShopInventoryRuleResponse = z.infer<typeof ShopInventoryRuleResponseSchema>

export type UpsertShopInventoryRuleRequest = {
  logicalStockMode: LogicalStockMode
  shareRatio: number
  sellableSource: SellableStockSource
  warehouseRegions: string[]
  warehouseCodes: string[]
  safetyStock: number
  reportEnabled: boolean
}

export const InventoryResponseSchema = z
  .object({
    id: z.number().nullable(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    availableQty: z.number(),
    lockedQty: z.number(),
    inTransitQty: z.number(),
    unavailableQty: z.number(),
    totalQty: z.number(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type InventoryResponse = z.infer<typeof InventoryResponseSchema>

export type QualityRequest = {
  warehouseCode: string
  skuCode: string
  quantity: number
  referenceCode: string
  referenceType: string
}

export type AdjustmentRequest = {
  warehouseCode: string
  skuCode: string
  qtyType: z.infer<typeof InventoryQtyTypeSchema>
  quantity: number
  referenceCode: string
  referenceType: string
}

export const WarehousePageSchema = pageSchema(WarehouseResponseSchema)
export const InventoryPageSchema = pageSchema(InventoryResponseSchema)

// 库存流水
export const InventoryTransactionSchema = z
  .object({
    id: z.number().nullable(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    txType: InventoryTxTypeSchema,
    qtyType: InventoryQtyTypeSchema,
    quantity: z.number(),
    balanceBefore: z.number(),
    balanceAfter: z.number(),
    referenceCode: z.string(),
    referenceType: z.string(),
    createdAt: z.string(),
  })
  .strict()
export type InventoryTransaction = z.infer<typeof InventoryTransactionSchema>
export const InventoryTransactionPageSchema = pageSchema(InventoryTransactionSchema)

// 入库单
export const InboundOrderItemSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    unitCostBase: z.union([z.number(), z.string()]).nullable().optional(),
    totalCostBase: z.union([z.number(), z.string()]).nullable().optional(),
    currencyCode: z.string().nullable().optional(),
    exchangeRate: z.union([z.number(), z.string()]).nullable().optional(),
  })
  .strict()
export const InboundOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    inboundOrderCode: z.string(),
    warehouseCode: z.string(),
    sourceType: InboundSourceTypeSchema,
    sourceCode: z.string(),
    status: InboundOrderStatusSchema,
    items: z.array(InboundOrderItemSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type InboundOrderResponse = z.infer<typeof InboundOrderResponseSchema>
export const InboundOrderPageSchema = pageSchema(InboundOrderResponseSchema)

export type CreateInboundOrderRequest = {
  inboundOrderCode: string
  warehouseCode: string
  sourceType: z.infer<typeof InboundSourceTypeSchema>
  sourceCode: string
  items: { skuCode: string; quantity: number }[]
}

// 出库单
export const OutboundOrderItemSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    confirmedQuantity: z.number(),
    unitCostBase: z.union([z.number(), z.string()]).nullable().optional(),
    totalCostBase: z.union([z.number(), z.string()]).nullable().optional(),
    currencyCode: z.string().nullable().optional(),
    exchangeRate: z.union([z.number(), z.string()]).nullable().optional(),
  })
  .strict()
export const OutboundOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    outboundOrderCode: z.string(),
    warehouseCode: z.string(),
    sourceType: OutboundSourceTypeSchema,
    sourceCode: z.string(),
    status: OutboundOrderStatusSchema,
    items: z.array(OutboundOrderItemSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type OutboundOrderResponse = z.infer<typeof OutboundOrderResponseSchema>
export const OutboundOrderPageSchema = pageSchema(OutboundOrderResponseSchema)

export type CreateOutboundOrderRequest = {
  outboundOrderCode: string
  warehouseCode: string
  sourceType: z.infer<typeof OutboundSourceTypeSchema>
  sourceCode: string
  items: { skuCode: string; quantity: number }[]
}

export type ConfirmPartialRequest = {
  items: { skuCode: string; quantity: number }[]
  shipmentCode?: string | null
  destinationWarehouseCode?: string | null
}

// ---- 阶段 3 第 2 站：SKU 级覆写规则、中央/逻辑/可售库存与对账 ----

export const ChannelRecalcTriggerReasonSchema = z.enum([
  "INVENTORY_CHANGED",
  "GOODS_CHANGED",
  "SHOP_RULE_CHANGED",
  "SKU_RULE_CHANGED",
  "WAREHOUSE_CHANGED",
  "MANUAL_RECONCILE",
  "SCHEDULED_RECONCILE",
])
export type ChannelRecalcTriggerReason = z.infer<typeof ChannelRecalcTriggerReasonSchema>
export const ChannelRecalcTriggerReasonLabels: Record<ChannelRecalcTriggerReason, string> = {
  INVENTORY_CHANGED: "物理库存变动",
  GOODS_CHANGED: "商品刊登变更",
  SHOP_RULE_CHANGED: "店铺规则变更",
  SKU_RULE_CHANGED: "SKU 覆写变更",
  WAREHOUSE_CHANGED: "仓库变更",
  MANUAL_RECONCILE: "人工对账",
  SCHEDULED_RECONCILE: "定时对账",
}

export const ShopSkuInventoryRuleResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    skuCode: z.string(),
    modeOverride: LogicalStockModeSchema.nullable(),
    exclusiveQuota: z.number().nullable(),
    exclusivePriority: z.number(),
    shareRatioOverride: z.number().nullable(),
    safetyStockOverride: z.number().nullable(),
    reportEnabledOverride: z.boolean().nullable(),
    createdAt: z.string().nullable(),
    updatedAt: z.string().nullable(),
  })
  .strict()
export type ShopSkuInventoryRuleResponse = z.infer<typeof ShopSkuInventoryRuleResponseSchema>

export type UpsertShopSkuInventoryRuleRequest = {
  modeOverride?: LogicalStockMode | null
  exclusiveQuota?: number | null
  exclusivePriority?: number
  shareRatioOverride?: number | null
  safetyStockOverride?: number | null
  reportEnabledOverride?: boolean | null
}

export const WarehouseStockBreakdownSchema = z
  .object({
    warehouseCode: z.string(),
    warehouseName: z.string(),
    regionCode: z.string().nullable(),
    availableQty: z.number(),
    lockedQty: z.number(),
    inTransitQty: z.number(),
    unavailableQty: z.number(),
  })
  .strict()
export type WarehouseStockBreakdown = z.infer<typeof WarehouseStockBreakdownSchema>

export const CentralInventoryResponseSchema = z
  .object({
    skuCode: z.string(),
    scopeKey: z.string(),
    centralAvailableQty: z.number(),
    totalLockedQty: z.number(),
    totalInTransitQty: z.number(),
    totalUnavailableQty: z.number(),
    warehouses: z.array(WarehouseStockBreakdownSchema),
  })
  .strict()
export type CentralInventoryResponse = z.infer<typeof CentralInventoryResponseSchema>
export const CentralInventoryPageSchema = pageSchema(CentralInventoryResponseSchema)

export const LogicalInventoryResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    skuCode: z.string(),
    scopeKey: z.string(),
    logicalMode: LogicalStockModeSchema,
    centralQty: z.number(),
    allocatedQty: z.number(),
    ratioNormalized: z.boolean(),
    calcVersion: z.number(),
    updatedAt: z.string().nullable(),
    createdAt: z.string().nullable(),
  })
  .strict()
export type LogicalInventoryResponse = z.infer<typeof LogicalInventoryResponseSchema>
export const LogicalInventoryPageSchema = pageSchema(LogicalInventoryResponseSchema)

export const LogicalInventoryFlowResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    skuCode: z.string(),
    scopeKey: z.string(),
    logicalMode: LogicalStockModeSchema,
    qtyBefore: z.number(),
    qtyAfter: z.number(),
    delta: z.number(),
    centralQty: z.number(),
    triggerReason: ChannelRecalcTriggerReasonSchema,
    referenceCode: z.string().nullable(),
    createdAt: z.string().nullable(),
  })
  .strict()
export type LogicalInventoryFlowResponse = z.infer<typeof LogicalInventoryFlowResponseSchema>
export const LogicalInventoryFlowPageSchema = pageSchema(LogicalInventoryFlowResponseSchema)

export const CrossPoolOverlapWarningSchema = z
  .object({
    scopeKeyA: z.string(),
    shopCodesA: z.array(z.string()),
    scopeKeyB: z.string(),
    shopCodesB: z.array(z.string()),
    overlappingWarehouseCodes: z.array(z.string()),
  })
  .strict()
export type CrossPoolOverlapWarning = z.infer<typeof CrossPoolOverlapWarningSchema>

export const SellableInventorySnapshotResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    platformSku: z.string(),
    skuCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    sellableSource: SellableStockSourceSchema,
    scopeKey: z.string(),
    baseQty: z.number(),
    safetyStock: z.number(),
    sellableQty: z.number(),
    lastDispatchedQty: z.number().nullable(),
    reportVersion: z.number(),
    lastCalculatedAt: z.string(),
    lastDispatchedAt: z.string().nullable(),
    updatedAt: z.string().nullable(),
    createdAt: z.string().nullable(),
  })
  .strict()
export type SellableInventorySnapshotResponse = z.infer<
  typeof SellableInventorySnapshotResponseSchema
>
export const SellableInventorySnapshotPageSchema = pageSchema(
  SellableInventorySnapshotResponseSchema,
)

export const SellableInventoryQueryResponseSchema = z
  .object({
    snapshots: SellableInventorySnapshotPageSchema,
    crossPoolWarnings: z.array(CrossPoolOverlapWarningSchema),
  })
  .strict()
export type SellableInventoryQueryResponse = z.infer<typeof SellableInventoryQueryResponseSchema>

export type ChannelReconcileRequest = {
  skuCode?: string | null
  shopCode?: string | null
  forceReport?: boolean
}

export const ChannelReconcileResponseSchema = z
  .object({
    triggeredSkus: z.number(),
    recalculatedSkus: z.number(),
    dispatchedReports: z.number(),
    skippedReports: z.number(),
    failedSkus: z.array(z.string()),
  })
  .strict()
export type ChannelReconcileResponse = z.infer<typeof ChannelReconcileResponseSchema>

export interface SharedPoolRatioOverflowWarning {
  scopeKey: string
  totalRatio: number
  shopCodes: string[]
}

export function resolveRuleScopeKey(rule: ShopInventoryRuleResponse): string {
  const codes = Array.from(new Set(rule.warehouseCodes.map((c) => c.trim()).filter(Boolean))).sort()
  if (codes.length > 0) {
    return `WH:${codes.join(",")}`
  }
  const regions = Array.from(
    new Set(rule.warehouseRegions.map((r) => r.trim().toUpperCase()).filter(Boolean)),
  ).sort()
  if (regions.length > 0) {
    return `REGION:${regions.join(",")}`
  }
  return "GLOBAL"
}

/** 检测同分池内 SHARED_POOL 比例和超过 1.0 的风险配置（用于前端即时警示） */
export function detectSharedPoolRatioOverflow(
  rules: ShopInventoryRuleResponse[],
): SharedPoolRatioOverflowWarning[] {
  const grouped = new Map<string, { totalRatio: number; shopCodes: string[] }>()
  for (const rule of rules) {
    if (rule.logicalStockMode !== "SHARED_POOL") continue
    const scopeKey = resolveRuleScopeKey(rule)
    const entry = grouped.get(scopeKey) ?? { totalRatio: 0, shopCodes: [] }
    entry.totalRatio += rule.shareRatio
    entry.shopCodes.push(rule.shopCode)
    grouped.set(scopeKey, entry)
  }
  const warnings: SharedPoolRatioOverflowWarning[] = []
  for (const [scopeKey, entry] of grouped.entries()) {
    if (entry.totalRatio > 1.00001) {
      warnings.push({
        scopeKey,
        totalRatio: Math.round(entry.totalRatio * 10000) / 10000,
        shopCodes: entry.shopCodes.sort(),
      })
    }
  }
  return warnings.sort((a, b) => a.scopeKey.localeCompare(b.scopeKey))
}

// ---- 阶段 3 第 3 站：存货移动加权平均（WAC）CQRS 成本与审计 ----

const CostDecimal = z.union([z.number(), z.string()])

export const CostLedgerEntryTypeSchema = z.enum([
  "PURCHASE_INBOUND",
  "SALES_OUTBOUND",
  "PURCHASE_RETURN_OUT",
  "TRANSFER_OUT",
  "TRANSFER_IN",
  "RETURN_INBOUND",
  "STOCK_ADJUST_IN",
  "STOCK_ADJUST_OUT",
  "RED_REVERSAL",
  "BLUE_DEDUCTION",
  "BLUE_SUPPLEMENT",
  "MANUAL_REVALUATION",
])
export type CostLedgerEntryType = z.infer<typeof CostLedgerEntryTypeSchema>

export const CostAdjustmentTypeSchema = z.enum([
  "RED_REVERSAL",
  "BLUE_DEDUCTION",
  "BLUE_SUPPLEMENT",
  "MANUAL_REVALUATION",
])
export type CostAdjustmentType = z.infer<typeof CostAdjustmentTypeSchema>
export const CostAdjustmentTypeLabels: Record<CostAdjustmentType, string> = {
  RED_REVERSAL: "红冲",
  BLUE_DEDUCTION: "蓝减",
  BLUE_SUPPLEMENT: "蓝补",
  MANUAL_REVALUATION: "人工重估",
}

export const CostAdjustmentModeSchema = z.enum(["PROSPECTIVE_CURRENT", "RETROACTIVE_REPLAY"])
export type CostAdjustmentMode = z.infer<typeof CostAdjustmentModeSchema>
export const CostAdjustmentModeLabels: Record<CostAdjustmentMode, string> = {
  PROSPECTIVE_CURRENT: "当期即时重算",
  RETROACTIVE_REPLAY: "未关账期事件重放",
}

export const CostSnapshotAllocationStrategySchema = z.enum([
  "PROPORTIONAL_ON_HAND",
  "ABSORB_ALL_WITH_FLOOR",
])
export type CostSnapshotAllocationStrategy = z.infer<typeof CostSnapshotAllocationStrategySchema>

export const CostVarianceTypeSchema = z.enum([
  "MISSING_COST_BASIS",
  "PURCHASE_RETURN_VARIANCE",
  "SOLD_PORTION_VARIANCE",
  "NEGATIVE_FLOOR_VARIANCE",
  "ZERO_STOCK_VARIANCE",
  "RETROACTIVE_COGS_ADJUSTMENT",
])
export type CostVarianceType = z.infer<typeof CostVarianceTypeSchema>

export const AccountingPeriodStatusSchema = z.enum(["OPEN", "CLOSING", "CLOSED"])
export type AccountingPeriodStatus = z.infer<typeof AccountingPeriodStatusSchema>

export const TransferTransitCostStatusSchema = z.enum(["IN_TRANSIT", "CAPITALIZED"])
export type TransferTransitCostStatus = z.infer<typeof TransferTransitCostStatusSchema>

export const InventoryCostSnapshotResponseSchema = z
  .object({
    id: z.number().nullable(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    onHandQty: z.number(),
    totalCostBase: CostDecimal,
    movingAvgUnitCost: CostDecimal,
    lastLedgerSeq: z.number(),
    snapshotVersion: z.number(),
    projectionEpoch: z.number(),
    lastCostChangeAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type InventoryCostSnapshotResponse = z.infer<typeof InventoryCostSnapshotResponseSchema>
export const InventoryCostSnapshotPageSchema = pageSchema(InventoryCostSnapshotResponseSchema)

export const InventoryCostLedgerResponseSchema = z
  .object({
    id: z.number().nullable(),
    ledgerCode: z.string(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    ledgerSeq: z.number(),
    periodKey: z.string(),
    idempotencyKey: z.string(),
    entryType: CostLedgerEntryTypeSchema,
    sourceDocType: z.string(),
    sourceDocCode: z.string(),
    reversalOfLedgerId: z.number().nullable(),
    effectiveTargetSeq: z.number().nullable(),
    batchAdjustCode: z.string().nullable(),
    qtyDelta: z.number(),
    costDeltaBase: CostDecimal,
    unitCostApplied: CostDecimal,
    currencyCode: z.string(),
    exchangeRate: CostDecimal,
    originalAmount: CostDecimal.nullable(),
    occurredAt: z.string(),
    createdBy: z.string(),
  })
  .strict()
export type InventoryCostLedgerResponse = z.infer<typeof InventoryCostLedgerResponseSchema>
export const InventoryCostLedgerPageSchema = pageSchema(InventoryCostLedgerResponseSchema)

export const CostVarianceEntryResponseSchema = z
  .object({
    id: z.number().nullable(),
    varianceCode: z.string(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    periodKey: z.string(),
    varianceType: CostVarianceTypeSchema,
    amountBase: CostDecimal,
    sourceDocType: z.string(),
    sourceDocCode: z.string(),
    ledgerId: z.number().nullable(),
    adjustmentCode: z.string().nullable(),
    remark: z.string().nullable(),
    createdAt: z.string(),
  })
  .strict()
export type CostVarianceEntryResponse = z.infer<typeof CostVarianceEntryResponseSchema>
export const CostVarianceEntryPageSchema = pageSchema(CostVarianceEntryResponseSchema)

export const TransferInTransitCostResponseSchema = z
  .object({
    id: z.number().nullable(),
    shipmentCode: z.string(),
    transferOrderCode: z.string(),
    fromWarehouseCode: z.string(),
    toWarehouseCode: z.string(),
    skuCode: z.string(),
    quantity: z.number(),
    goodsCostBase: CostDecimal,
    allocatedFreightBase: CostDecimal,
    status: TransferTransitCostStatusSchema,
    outboundOrderCode: z.string().nullable(),
    inboundOrderCode: z.string().nullable(),
    capitalizedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type TransferInTransitCostResponse = z.infer<typeof TransferInTransitCostResponseSchema>
export const TransferInTransitCostPageSchema = pageSchema(TransferInTransitCostResponseSchema)

export const InventoryCostPriceSnapshotResponseSchema = z
  .object({
    id: z.number().nullable(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    projectionEpoch: z.number(),
    snapshotVersion: z.number(),
    ledgerSeq: z.number(),
    ledgerId: z.number(),
    effectiveAt: z.string(),
    changeType: z.string(),
    qtyBefore: z.number(),
    qtyAfter: z.number(),
    totalCostBefore: CostDecimal,
    totalCostAfter: CostDecimal,
    unitCostBefore: CostDecimal,
    unitCostAfter: CostDecimal,
    isActive: z.boolean(),
    supersededByEpoch: z.number().nullable(),
    adjustmentCode: z.string().nullable(),
    auditCode: z.string(),
  })
  .strict()
export type InventoryCostPriceSnapshotResponse = z.infer<
  typeof InventoryCostPriceSnapshotResponseSchema
>
export const InventoryCostPriceSnapshotPageSchema = pageSchema(
  InventoryCostPriceSnapshotResponseSchema,
)

export const PriceSnapshotDiffResponseSchema = z
  .object({
    warehouseCode: z.string(),
    skuCode: z.string(),
    fromEpoch: z.number(),
    toEpoch: z.number(),
    fromSnapshots: z.array(InventoryCostPriceSnapshotResponseSchema),
    toSnapshots: z.array(InventoryCostPriceSnapshotResponseSchema),
    fromFinalUnitCost: CostDecimal.nullable(),
    toFinalUnitCost: CostDecimal.nullable(),
    unitCostDiff: CostDecimal.nullable(),
    fromFinalTotalCost: CostDecimal.nullable(),
    toFinalTotalCost: CostDecimal.nullable(),
    totalCostDiff: CostDecimal.nullable(),
  })
  .strict()
export type PriceSnapshotDiffResponse = z.infer<typeof PriceSnapshotDiffResponseSchema>

export const CostSnapshotPreviewSchema = z
  .object({
    onHandQty: z.number(),
    totalCostBase: CostDecimal,
    movingAvgUnitCost: CostDecimal,
    snapshotVersion: z.number(),
    projectionEpoch: z.number(),
  })
  .strict()

export const CostAdjustmentExecutionResponseSchema = z
  .object({
    dryRun: z.boolean(),
    adjustmentCode: z.string(),
    batchAdjustCode: z.string().nullable().optional(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    adjustmentType: CostAdjustmentTypeSchema,
    adjustmentMode: CostAdjustmentModeSchema,
    allocationStrategy: CostSnapshotAllocationStrategySchema.nullable().optional(),
    deltaQty: z.number(),
    deltaCostBase: CostDecimal,
    absorbedCostBase: CostDecimal,
    soldPortionVarianceBase: CostDecimal.optional(),
    negativeFloorVarianceBase: CostDecimal.optional(),
    zeroStockVarianceBase: CostDecimal.optional(),
    retroactiveCogsAdjustmentBase: CostDecimal.optional(),
    before: CostSnapshotPreviewSchema,
    after: CostSnapshotPreviewSchema,
    ledgerId: z.number().nullable().optional(),
    repostLedgerId: z.number().nullable().optional(),
    auditCode: z.string().nullable().optional(),
    newProjectionEpoch: z.number().nullable().optional(),
  })
  .strict()
export type CostAdjustmentExecutionResponse = z.infer<typeof CostAdjustmentExecutionResponseSchema>

export const InventoryCostAdjustmentResponseSchema = z
  .object({
    id: z.number().nullable(),
    adjustmentCode: z.string(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    adjustmentType: CostAdjustmentTypeSchema,
    adjustmentMode: CostAdjustmentModeSchema,
    allocationStrategy: CostSnapshotAllocationStrategySchema.nullable(),
    sourceDocType: z.string(),
    sourceDocCode: z.string(),
    targetLedgerId: z.number().nullable(),
    batchAdjustCode: z.string().nullable(),
    originalBatchQty: z.number().nullable(),
    deltaQty: z.number(),
    deltaCostBase: CostDecimal,
    absorbedCostBase: CostDecimal,
    varianceCostBase: CostDecimal,
    periodKey: z.string(),
    reasonCode: z.string(),
    reasonDetail: z.string(),
    operatorId: z.string(),
    auditCode: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type InventoryCostAdjustmentResponse = z.infer<typeof InventoryCostAdjustmentResponseSchema>
export const InventoryCostAdjustmentPageSchema = pageSchema(InventoryCostAdjustmentResponseSchema)

export const ProjectionRebuildResponseSchema = z
  .object({
    dryRun: z.boolean(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    checkpointPeriodKey: z.string().nullable(),
    checkpointLedgerSeq: z.number(),
    replayedLedgerCount: z.number(),
    previousEpoch: z.number(),
    newEpoch: z.number(),
    cogsDeltaBase: CostDecimal,
    before: CostSnapshotPreviewSchema,
    after: CostSnapshotPreviewSchema,
    auditCode: z.string().nullable().optional(),
  })
  .strict()
export type ProjectionRebuildResponse = z.infer<typeof ProjectionRebuildResponseSchema>

export const CostAccountingPeriodResponseSchema = z
  .object({
    id: z.number().nullable(),
    periodKey: z.string(),
    periodStart: z.string(),
    periodEnd: z.string(),
    status: AccountingPeriodStatusSchema,
    closedBy: z.string().nullable(),
    closedAt: z.string().nullable(),
    snapshotCount: z.number(),
    totalInventoryValueBase: CostDecimal,
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type CostAccountingPeriodResponse = z.infer<typeof CostAccountingPeriodResponseSchema>

export const InventoryCostAuditLogResponseSchema = z
  .object({
    id: z.number().nullable(),
    auditCode: z.string(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    actionType: z.string(),
    adjustmentCode: z.string().nullable(),
    ledgerId: z.number().nullable(),
    sourceDocType: z.string(),
    sourceDocCode: z.string(),
    beforeSnapshotJson: z.string(),
    afterSnapshotJson: z.string(),
    deltaQty: z.number(),
    deltaCostBase: CostDecimal,
    varianceAmountBase: CostDecimal,
    reasonCode: z.string(),
    reasonDetail: z.string(),
    operatorId: z.string(),
    operatorName: z.string().nullable(),
    traceId: z.string().nullable(),
    prevHash: z.string(),
    recordHash: z.string(),
    createdAt: z.string(),
  })
  .strict()
export type InventoryCostAuditLogResponse = z.infer<typeof InventoryCostAuditLogResponseSchema>
export const InventoryCostAuditLogPageSchema = pageSchema(InventoryCostAuditLogResponseSchema)

export const AuditChainVerificationResponseSchema = z
  .object({
    warehouseCode: z.string(),
    skuCode: z.string(),
    valid: z.boolean(),
    recordCount: z.number(),
    brokenAtAuditCode: z.string().nullable().optional(),
    expectedPrevHash: z.string().nullable().optional(),
    actualPrevHash: z.string().nullable().optional(),
    expectedRecordHash: z.string().nullable().optional(),
    actualRecordHash: z.string().nullable().optional(),
  })
  .strict()
export type AuditChainVerificationResponse = z.infer<typeof AuditChainVerificationResponseSchema>

export type BlueCostAdjustmentRequest = {
  adjustmentCode?: string
  warehouseCode: string
  skuCode: string
  adjustmentType: "BLUE_DEDUCTION" | "BLUE_SUPPLEMENT"
  deltaCostBase: number
  mode?: CostAdjustmentMode
  allocationStrategy?: CostSnapshotAllocationStrategy
  targetLedgerId?: number | null
  originalBatchQty?: number | null
  reasonCode: string
  reasonDetail: string
  dryRun?: boolean
}

export type RedReversalRequest = {
  adjustmentCode?: string
  targetLedgerId: number
  reverseQty?: number | null
  mode?: CostAdjustmentMode
  allocationStrategy?: CostSnapshotAllocationStrategy
  originalBatchQty?: number | null
  reasonCode: string
  reasonDetail: string
  dryRun?: boolean
}

export type RedReverseAndRepostRequest = {
  adjustmentCode?: string
  targetLedgerId: number
  newQty: number
  newTotalCostBase: number
  mode?: CostAdjustmentMode
  reasonCode: string
  reasonDetail: string
  dryRun?: boolean
}

export type ManualRevaluationRequest = {
  adjustmentCode?: string
  warehouseCode: string
  skuCode: string
  targetUnitCost?: number | null
  targetTotalCostBase?: number | null
  reasonCode: string
  reasonDetail: string
  dryRun?: boolean
}

export type RebuildProjectionRequest = {
  warehouseCode: string
  skuCode: string
  reasonCode?: string
  reasonDetail?: string
  dryRun?: boolean
}

/** 前端纯函数试算当期蓝减/蓝补/重估对存货价格快照的影响（与后端 InventoryWacCalculator 对齐）。 */
export function previewProspectiveAdjustment(params: {
  onHandQty: number
  totalCostBase: number
  movingAvgUnitCost: number
  deltaCostBase: number
  strategy: CostSnapshotAllocationStrategy
  originalBatchQty?: number | null
}): {
  absorbedCostBase: number
  soldPortionVarianceBase: number
  negativeFloorVarianceBase: number
  zeroStockVarianceBase: number
  totalCostAfter: number
  unitCostAfter: number
} {
  const round4 = (n: number) => Math.round(n * 10000) / 10000
  const round6 = (n: number) => Math.round(n * 1000000) / 1000000
  const { onHandQty: q0, totalCostBase: c0, movingAvgUnitCost: p0, strategy } = params
  const dC = round4(params.deltaCostBase)

  if (q0 <= 0) {
    return {
      absorbedCostBase: 0,
      soldPortionVarianceBase: 0,
      negativeFloorVarianceBase: 0,
      zeroStockVarianceBase: dC,
      totalCostAfter: 0,
      unitCostAfter: round6(p0),
    }
  }

  let dCRaw = dC
  let soldVar = 0
  if (
    strategy === "PROPORTIONAL_ON_HAND" &&
    params.originalBatchQty != null &&
    params.originalBatchQty > 0
  ) {
    const eff = Math.min(q0, params.originalBatchQty)
    dCRaw = round4((dC * eff) / params.originalBatchQty)
    soldVar = round4(dC - dCRaw)
  }

  const tentative = round4(c0 + dCRaw)
  if (tentative < 0) {
    const absorbed = round4(-c0)
    const floorVar = round4(dCRaw - absorbed)
    return {
      absorbedCostBase: absorbed,
      soldPortionVarianceBase: soldVar,
      negativeFloorVarianceBase: floorVar,
      zeroStockVarianceBase: 0,
      totalCostAfter: 0,
      unitCostAfter: 0,
    }
  }
  return {
    absorbedCostBase: dCRaw,
    soldPortionVarianceBase: soldVar,
    negativeFloorVarianceBase: 0,
    zeroStockVarianceBase: 0,
    totalCostAfter: tentative,
    unitCostAfter: round6(tentative / q0),
  }
}
