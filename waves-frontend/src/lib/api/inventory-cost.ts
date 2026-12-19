import type { Page } from "@/lib/schemas/common"
import {
  type AuditChainVerificationResponse,
  AuditChainVerificationResponseSchema,
  type BlueCostAdjustmentRequest,
  type CostAccountingPeriodResponse,
  CostAccountingPeriodResponseSchema,
  type CostAdjustmentExecutionResponse,
  CostAdjustmentExecutionResponseSchema,
  CostVarianceEntryPageSchema,
  type CostVarianceEntryResponse,
  InventoryCostAdjustmentPageSchema,
  type InventoryCostAdjustmentResponse,
  InventoryCostAuditLogPageSchema,
  type InventoryCostAuditLogResponse,
  InventoryCostLedgerPageSchema,
  type InventoryCostLedgerResponse,
  InventoryCostPriceSnapshotPageSchema,
  type InventoryCostPriceSnapshotResponse,
  InventoryCostPriceSnapshotResponseSchema,
  InventoryCostSnapshotPageSchema,
  type InventoryCostSnapshotResponse,
  InventoryCostSnapshotResponseSchema,
  type ManualRevaluationRequest,
  type PriceSnapshotDiffResponse,
  PriceSnapshotDiffResponseSchema,
  type ProjectionRebuildResponse,
  ProjectionRebuildResponseSchema,
  type RebuildProjectionRequest,
  type RedReversalRequest,
  type RedReverseAndRepostRequest,
  TransferInTransitCostPageSchema,
  type TransferInTransitCostResponse,
} from "@/lib/schemas/inventory"
import { z } from "zod"
import { apiGet, apiPost } from "./client"

export function listInventoryCostSnapshots(
  page = 0,
  size = 20,
  filters?: { warehouseCode?: string; skuCode?: string },
): Promise<Page<InventoryCostSnapshotResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  return apiGet(`/inventory/cost/snapshots?${qs}`, InventoryCostSnapshotPageSchema)
}

export function getInventoryCostSnapshot(
  warehouseCode: string,
  skuCode: string,
): Promise<InventoryCostSnapshotResponse> {
  return apiGet(
    `/inventory/cost/snapshots/${encodeURIComponent(warehouseCode)}/${encodeURIComponent(skuCode)}`,
    InventoryCostSnapshotResponseSchema,
  )
}

export function listInventoryCostLedgers(
  page = 0,
  size = 20,
  filters?: {
    warehouseCode?: string
    skuCode?: string
    periodKey?: string
    sourceDocCode?: string
  },
): Promise<Page<InventoryCostLedgerResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.periodKey?.trim()) qs.set("periodKey", filters.periodKey.trim())
  if (filters?.sourceDocCode?.trim()) qs.set("sourceDocCode", filters.sourceDocCode.trim())
  return apiGet(`/inventory/cost/ledgers?${qs}`, InventoryCostLedgerPageSchema)
}

export function listInventoryCostVariances(
  page = 0,
  size = 20,
  filters?: {
    warehouseCode?: string
    skuCode?: string
    periodKey?: string
    varianceType?: string
  },
): Promise<Page<CostVarianceEntryResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.periodKey?.trim()) qs.set("periodKey", filters.periodKey.trim())
  if (filters?.varianceType?.trim()) qs.set("varianceType", filters.varianceType.trim())
  return apiGet(`/inventory/cost/variances?${qs}`, CostVarianceEntryPageSchema)
}

export function listTransferInTransitCosts(
  page = 0,
  size = 20,
  filters?: {
    shipmentCode?: string
    transferOrderCode?: string
    toWarehouseCode?: string
    status?: string
  },
): Promise<Page<TransferInTransitCostResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shipmentCode?.trim()) qs.set("shipmentCode", filters.shipmentCode.trim())
  if (filters?.transferOrderCode?.trim())
    qs.set("transferOrderCode", filters.transferOrderCode.trim())
  if (filters?.toWarehouseCode?.trim()) qs.set("toWarehouseCode", filters.toWarehouseCode.trim())
  if (filters?.status?.trim()) qs.set("status", filters.status.trim())
  return apiGet(`/inventory/cost/in-transit?${qs}`, TransferInTransitCostPageSchema)
}

export function listInventoryCostPriceSnapshots(
  page = 0,
  size = 20,
  filters?: {
    warehouseCode?: string
    skuCode?: string
    projectionEpoch?: number
    activeOnly?: boolean
  },
): Promise<Page<InventoryCostPriceSnapshotResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.projectionEpoch !== undefined)
    qs.set("projectionEpoch", String(filters.projectionEpoch))
  if (filters?.activeOnly !== undefined) qs.set("activeOnly", String(filters.activeOnly))
  return apiGet(`/inventory/cost/price-snapshots?${qs}`, InventoryCostPriceSnapshotPageSchema)
}

export function getPriceSnapshotAsOf(
  warehouseCode: string,
  skuCode: string,
  asOf: string,
): Promise<InventoryCostPriceSnapshotResponse> {
  const qs = new URLSearchParams({ warehouseCode, skuCode, asOf })
  return apiGet(
    `/inventory/cost/price-snapshots/as-of?${qs}`,
    InventoryCostPriceSnapshotResponseSchema,
  )
}

export function diffPriceSnapshots(
  warehouseCode: string,
  skuCode: string,
  fromEpoch: number,
  toEpoch: number,
): Promise<PriceSnapshotDiffResponse> {
  const qs = new URLSearchParams({
    warehouseCode,
    skuCode,
    fromEpoch: String(fromEpoch),
    toEpoch: String(toEpoch),
  })
  return apiGet(`/inventory/cost/price-snapshots/diff?${qs}`, PriceSnapshotDiffResponseSchema)
}

export function listInventoryCostAdjustments(
  page = 0,
  size = 20,
  filters?: {
    warehouseCode?: string
    skuCode?: string
    adjustmentType?: string
    periodKey?: string
  },
): Promise<Page<InventoryCostAdjustmentResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.adjustmentType?.trim()) qs.set("adjustmentType", filters.adjustmentType.trim())
  if (filters?.periodKey?.trim()) qs.set("periodKey", filters.periodKey.trim())
  return apiGet(`/inventory/cost/adjustments?${qs}`, InventoryCostAdjustmentPageSchema)
}

export function applyRedReversal(
  body: RedReversalRequest,
): Promise<CostAdjustmentExecutionResponse> {
  return apiPost(
    "/inventory/cost/adjustments/red-reversal",
    CostAdjustmentExecutionResponseSchema,
    body,
  )
}

export function applyBlueAdjustment(
  body: BlueCostAdjustmentRequest,
): Promise<CostAdjustmentExecutionResponse> {
  return apiPost(
    "/inventory/cost/adjustments/blue-adjustment",
    CostAdjustmentExecutionResponseSchema,
    body,
  )
}

export function applyRedReverseAndRepost(
  body: RedReverseAndRepostRequest,
): Promise<CostAdjustmentExecutionResponse> {
  return apiPost(
    "/inventory/cost/adjustments/red-reverse-and-repost",
    CostAdjustmentExecutionResponseSchema,
    body,
  )
}

export function applyManualRevaluation(
  body: ManualRevaluationRequest,
): Promise<CostAdjustmentExecutionResponse> {
  return apiPost(
    "/inventory/cost/adjustments/manual-revaluation",
    CostAdjustmentExecutionResponseSchema,
    body,
  )
}

export function rebuildCostProjection(
  body: RebuildProjectionRequest,
): Promise<ProjectionRebuildResponse> {
  return apiPost("/inventory/cost/projections/rebuild", ProjectionRebuildResponseSchema, body)
}

export function listCostAccountingPeriods(): Promise<CostAccountingPeriodResponse[]> {
  return apiGet("/inventory/cost/periods", z.array(CostAccountingPeriodResponseSchema))
}

export function closeCostAccountingPeriod(
  periodKey: string,
): Promise<CostAccountingPeriodResponse> {
  return apiPost(
    `/inventory/cost/periods/${encodeURIComponent(periodKey)}/close`,
    CostAccountingPeriodResponseSchema,
  )
}

export function listInventoryCostAudits(
  page = 0,
  size = 20,
  filters?: { warehouseCode?: string; skuCode?: string; actionType?: string },
): Promise<Page<InventoryCostAuditLogResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.warehouseCode?.trim()) qs.set("warehouseCode", filters.warehouseCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.actionType?.trim()) qs.set("actionType", filters.actionType.trim())
  return apiGet(`/inventory/cost/audits?${qs}`, InventoryCostAuditLogPageSchema)
}

export function verifyInventoryCostAuditChain(
  warehouseCode: string,
  skuCode: string,
): Promise<AuditChainVerificationResponse> {
  const qs = new URLSearchParams({ warehouseCode, skuCode })
  return apiGet(`/inventory/cost/audits/verify-chain?${qs}`, AuditChainVerificationResponseSchema)
}
