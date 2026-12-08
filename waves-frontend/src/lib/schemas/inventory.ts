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
