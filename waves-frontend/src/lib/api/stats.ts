import {
  type StatsFulfillmentResponse,
  StatsFulfillmentResponseSchema,
  type StatsInventoryValuationResponse,
  StatsInventoryValuationResponseSchema,
  type StatsOverviewResponse,
  StatsOverviewResponseSchema,
  type StatsRebuildResult,
  StatsRebuildResultSchema,
  type StatsShopsResponse,
  StatsShopsResponseSchema,
  type StatsSkuDimension,
  type StatsSkuSort,
  type StatsTopSkusResponse,
  StatsTopSkusResponseSchema,
  type StatsTrendsResponse,
  StatsTrendsResponseSchema,
} from "@/lib/schemas/stats"
import type { ZodType, ZodTypeDef } from "zod"
import { apiGet, apiPost } from "./client"

/** 兼容包含 `.transform()`（如 BigDecimal string|number -> number）的 Zod schema。 */
function statsGet<T>(path: string, schema: ZodType<T, ZodTypeDef, unknown>): Promise<T> {
  return apiGet(path, schema as unknown as ZodType<T>)
}

export function getStatsOverview(from?: string, to?: string): Promise<StatsOverviewResponse> {
  const qs = new URLSearchParams()
  if (from) qs.set("from", from)
  if (to) qs.set("to", to)
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/overview${suffix}`, StatsOverviewResponseSchema)
}

export function getStatsTrends(from?: string, to?: string): Promise<StatsTrendsResponse> {
  const qs = new URLSearchParams()
  if (from) qs.set("from", from)
  if (to) qs.set("to", to)
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/trends${suffix}`, StatsTrendsResponseSchema)
}

export function getStatsShops(params?: {
  from?: string
  to?: string
  salesPlatform?: string
}): Promise<StatsShopsResponse> {
  const qs = new URLSearchParams()
  if (params?.from) qs.set("from", params.from)
  if (params?.to) qs.set("to", params.to)
  if (params?.salesPlatform?.trim()) qs.set("salesPlatform", params.salesPlatform.trim())
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/shops${suffix}`, StatsShopsResponseSchema)
}

export function getStatsTopSkus(params?: {
  from?: string
  to?: string
  dimension?: StatsSkuDimension
  sort?: StatsSkuSort
  limit?: number
}): Promise<StatsTopSkusResponse> {
  const qs = new URLSearchParams()
  if (params?.from) qs.set("from", params.from)
  if (params?.to) qs.set("to", params.to)
  if (params?.dimension) qs.set("dimension", params.dimension)
  if (params?.sort) qs.set("sort", params.sort)
  if (params?.limit !== undefined) qs.set("limit", String(params.limit))
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/skus/top${suffix}`, StatsTopSkusResponseSchema)
}

export function getStatsInventoryValuation(params?: {
  warehouseCode?: string
  page?: number
  size?: number
}): Promise<StatsInventoryValuationResponse> {
  const qs = new URLSearchParams()
  if (params?.warehouseCode?.trim()) qs.set("warehouseCode", params.warehouseCode.trim())
  if (params?.page !== undefined) qs.set("page", String(params.page))
  if (params?.size !== undefined) qs.set("size", String(params.size))
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/inventory-valuation${suffix}`, StatsInventoryValuationResponseSchema)
}

export function getStatsFulfillment(from?: string, to?: string): Promise<StatsFulfillmentResponse> {
  const qs = new URLSearchParams()
  if (from) qs.set("from", from)
  if (to) qs.set("to", to)
  const suffix = qs.toString() ? `?${qs}` : ""
  return statsGet(`/stats/fulfillment${suffix}`, StatsFulfillmentResponseSchema)
}

export function triggerStatsRebuild(payload?: {
  fromDate?: string
  toDate?: string
}): Promise<StatsRebuildResult> {
  return apiPost("/stats/admin/rebuild", StatsRebuildResultSchema, payload ?? {})
}
