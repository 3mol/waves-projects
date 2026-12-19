import { z } from "zod"
import { pageSchema } from "./common"

const DecimalField = z
  .union([z.number(), z.string()])
  .refine((v) => v !== "" && Number.isFinite(Number(v)), { message: "无效数值" })
  .transform((v) => Number(v))

export const StatsRangePresetSchema = z.enum(["7d", "30d", "90d"])
export type StatsRangePreset = z.infer<typeof StatsRangePresetSchema>

export const StatsRangeLabels: Record<StatsRangePreset, string> = {
  "7d": "近 7 天",
  "30d": "近 30 天",
  "90d": "近 90 天",
}

export const StatsSkuDimensionSchema = z.enum(["PLATFORM_SKU", "SKU"])
export type StatsSkuDimension = z.infer<typeof StatsSkuDimensionSchema>

export const StatsSkuSortSchema = z.enum(["revenue", "qty", "cogs"])
export type StatsSkuSort = z.infer<typeof StatsSkuSortSchema>

export const StatsOverviewPreviousPeriodSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    receivableBase: DecimalField,
    gmvEstimateBase: DecimalField,
    cogsBase: DecimalField,
    freightBase: DecimalField,
    grossProfitBase: DecimalField,
    grossMarginRate: DecimalField,
    orderCount: z.number(),
    orderUnits: z.number(),
  })
  .strict()
export type StatsOverviewPreviousPeriod = z.infer<typeof StatsOverviewPreviousPeriodSchema>

export const StatsOverviewResponseSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    receivableBase: DecimalField,
    gmvEstimateBase: DecimalField,
    cogsBase: DecimalField,
    freightBase: DecimalField,
    grossProfitBase: DecimalField,
    grossMarginRate: DecimalField,
    orderCount: z.number(),
    orderUnits: z.number(),
    purchaseInBase: DecimalField,
    purchaseReturnBase: DecimalField,
    extraCostBase: DecimalField,
    priceAdjustBase: DecimalField,
    costAdjustBase: DecimalField,
    inventoryTotalValueBase: DecimalField,
    inventoryTotalQty: z.number(),
    previous: StatsOverviewPreviousPeriodSchema,
  })
  .strict()
export type StatsOverviewResponse = z.infer<typeof StatsOverviewResponseSchema>

export const StatsTrendPointSchema = z
  .object({
    statDate: z.string(),
    receivableBase: DecimalField,
    gmvEstimateBase: DecimalField,
    cogsBase: DecimalField,
    freightBase: DecimalField,
    grossProfitBase: DecimalField,
    orderCount: z.number(),
    orderUnits: z.number(),
  })
  .strict()
export type StatsTrendPoint = z.infer<typeof StatsTrendPointSchema>

export const StatsTrendsResponseSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    points: z.array(StatsTrendPointSchema),
  })
  .strict()
export type StatsTrendsResponse = z.infer<typeof StatsTrendsResponseSchema>

export const StatsShopItemSchema = z
  .object({
    salesPlatform: z.string(),
    shopCode: z.string(),
    orderCount: z.number(),
    orderUnits: z.number(),
    gmvEstimateBase: DecimalField,
    averageOrderValueBase: DecimalField,
    shareRate: DecimalField,
  })
  .strict()
export type StatsShopItem = z.infer<typeof StatsShopItemSchema>

export const StatsShopsResponseSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    salesPlatform: z.string().nullable(),
    totalGmvEstimateBase: DecimalField,
    totalOrderCount: z.number(),
    totalOrderUnits: z.number(),
    shops: z.array(StatsShopItemSchema),
  })
  .strict()
export type StatsShopsResponse = z.infer<typeof StatsShopsResponseSchema>

export const StatsTopSkuItemSchema = z
  .object({
    skuKey: z.string(),
    salesQty: z.number(),
    revenueBase: DecimalField,
    cogsBase: DecimalField,
    adjustBase: DecimalField,
  })
  .strict()
export type StatsTopSkuItem = z.infer<typeof StatsTopSkuItemSchema>

export const StatsTopSkusResponseSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    dimension: StatsSkuDimensionSchema,
    sort: StatsSkuSortSchema,
    limit: z.number(),
    items: z.array(StatsTopSkuItemSchema),
  })
  .strict()
export type StatsTopSkusResponse = z.infer<typeof StatsTopSkusResponseSchema>

export const StatsWarehouseValuationSchema = z
  .object({
    warehouseCode: z.string(),
    skuCount: z.number(),
    onHandQty: z.number(),
    totalCostBase: DecimalField,
    shareRate: DecimalField,
  })
  .strict()
export type StatsWarehouseValuation = z.infer<typeof StatsWarehouseValuationSchema>

export const StatsInventoryValuationItemSchema = z
  .object({
    warehouseCode: z.string(),
    skuCode: z.string(),
    onHandQty: z.number(),
    totalCostBase: DecimalField,
    movingAvgUnitCost: DecimalField,
    lastLedgerSeq: z.number(),
    lastEventAt: z.string(),
  })
  .strict()
export type StatsInventoryValuationItem = z.infer<typeof StatsInventoryValuationItemSchema>

export const StatsInventoryValuationResponseSchema = z
  .object({
    warehouseCode: z.string().nullable(),
    totalOnHandQty: z.number(),
    totalCostBase: DecimalField,
    skuCount: z.number(),
    warehouses: z.array(StatsWarehouseValuationSchema),
    items: pageSchema(StatsInventoryValuationItemSchema),
  })
  .strict()
export type StatsInventoryValuationResponse = z.infer<typeof StatsInventoryValuationResponseSchema>

export const StatsFulfillmentResponseSchema = z
  .object({
    fromDate: z.string(),
    toDate: z.string(),
    shipmentsCompletedCount: z.number(),
    transfersCompletedCount: z.number(),
    transferItemsQty: z.number(),
    purchaseInBase: DecimalField,
    purchaseReturnBase: DecimalField,
    netPurchaseBase: DecimalField,
    extraCostBase: DecimalField,
    priceAdjustBase: DecimalField,
  })
  .strict()
export type StatsFulfillmentResponse = z.infer<typeof StatsFulfillmentResponseSchema>

export const StatsRebuildResultSchema = z
  .object({
    fromDate: z.string().nullable(),
    toDate: z.string().nullable(),
    fullRebuild: z.boolean(),
    replayedFacts: z.number(),
    durationMs: z.number(),
  })
  .strict()
export type StatsRebuildResult = z.infer<typeof StatsRebuildResultSchema>

function formatIsoDate(date: Date): string {
  const y = date.getUTCFullYear()
  const m = String(date.getUTCMonth() + 1).padStart(2, "0")
  const d = String(date.getUTCDate()).padStart(2, "0")
  return `${y}-${m}-${d}`
}

function parseIsoDateUtc(iso: string): Date {
  const [y, m, d] = iso.split("-").map(Number)
  return new Date(Date.UTC(y, (m ?? 1) - 1, d ?? 1))
}

export function resolveStatsDateRange(
  preset: StatsRangePreset,
  anchorDate: Date = new Date(),
): { from: string; to: string } {
  const days = preset === "90d" ? 90 : preset === "30d" ? 30 : 7
  const toUtc = new Date(
    Date.UTC(anchorDate.getFullYear(), anchorDate.getMonth(), anchorDate.getDate()),
  )
  const fromUtc = new Date(toUtc.getTime() - (days - 1) * 86_400_000)
  return { from: formatIsoDate(fromUtc), to: formatIsoDate(toUtc) }
}

export function computeDeltaPercent(current: number, previous: number): number | null {
  if (!Number.isFinite(current) || !Number.isFinite(previous) || previous === 0) {
    return null
  }
  return ((current - previous) / Math.abs(previous)) * 100
}

export function formatPercent(rate: number, digits = 1): string {
  if (!Number.isFinite(rate)) return "0.0%"
  return `${(rate * 100).toFixed(digits)}%`
}

export function fillMissingTrendDates(
  from: string,
  to: string,
  points: StatsTrendPoint[],
): StatsTrendPoint[] {
  const map = new Map(points.map((p) => [p.statDate, p]))
  const start = parseIsoDateUtc(from)
  const end = parseIsoDateUtc(to)
  const result: StatsTrendPoint[] = []
  for (let ts = start.getTime(); ts <= end.getTime(); ts += 86_400_000) {
    const key = formatIsoDate(new Date(ts))
    result.push(
      map.get(key) ?? {
        statDate: key,
        receivableBase: 0,
        gmvEstimateBase: 0,
        cogsBase: 0,
        freightBase: 0,
        grossProfitBase: 0,
        orderCount: 0,
        orderUnits: 0,
      },
    )
  }
  return result
}
