import {
  diffPriceSnapshots,
  getInventoryCostSnapshot,
  getPriceSnapshotAsOf,
  listCostAccountingPeriods,
  listInventoryCostAdjustments,
  listInventoryCostAudits,
  listInventoryCostLedgers,
  listInventoryCostPriceSnapshots,
  listInventoryCostSnapshots,
  listInventoryCostVariances,
  listTransferInTransitCosts,
  verifyInventoryCostAuditChain,
} from "@/lib/api/inventory-cost"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useInventoryCostSnapshotList(filters?: {
  warehouseCode?: string
  skuCode?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "snapshots", filters ?? {}],
    fetcher: (page, size) => listInventoryCostSnapshots(page, size, filters),
  })
}

export function useInventoryCostSnapshot(
  warehouseCode: string | undefined,
  skuCode: string | undefined,
) {
  return useQuery({
    queryKey: ["inventory-cost", "snapshot", warehouseCode, skuCode],
    queryFn: () => getInventoryCostSnapshot(warehouseCode as string, skuCode as string),
    enabled: Boolean(warehouseCode && skuCode),
  })
}

export function useInventoryCostLedgerList(filters?: {
  warehouseCode?: string
  skuCode?: string
  periodKey?: string
  sourceDocCode?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "ledgers", filters ?? {}],
    fetcher: (page, size) => listInventoryCostLedgers(page, size, filters),
  })
}

export function useInventoryCostVarianceList(filters?: {
  warehouseCode?: string
  skuCode?: string
  periodKey?: string
  varianceType?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "variances", filters ?? {}],
    fetcher: (page, size) => listInventoryCostVariances(page, size, filters),
  })
}

export function useTransferInTransitCostList(filters?: {
  shipmentCode?: string
  transferOrderCode?: string
  toWarehouseCode?: string
  status?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "in-transit", filters ?? {}],
    fetcher: (page, size) => listTransferInTransitCosts(page, size, filters),
  })
}

export function useInventoryCostPriceSnapshotList(filters?: {
  warehouseCode?: string
  skuCode?: string
  projectionEpoch?: number
  activeOnly?: boolean
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "price-snapshots", filters ?? {}],
    fetcher: (page, size) => listInventoryCostPriceSnapshots(page, size, filters),
  })
}

export function usePriceSnapshotAsOf(
  warehouseCode: string,
  skuCode: string,
  asOf: string,
  enabled = false,
) {
  return useQuery({
    queryKey: ["inventory-cost", "price-snapshots", "as-of", warehouseCode, skuCode, asOf],
    queryFn: () => getPriceSnapshotAsOf(warehouseCode, skuCode, asOf),
    enabled: enabled && Boolean(warehouseCode && skuCode && asOf),
  })
}

export function usePriceSnapshotDiff(
  warehouseCode: string,
  skuCode: string,
  fromEpoch: number,
  toEpoch: number,
  enabled = false,
) {
  return useQuery({
    queryKey: [
      "inventory-cost",
      "price-snapshots",
      "diff",
      warehouseCode,
      skuCode,
      fromEpoch,
      toEpoch,
    ],
    queryFn: () => diffPriceSnapshots(warehouseCode, skuCode, fromEpoch, toEpoch),
    enabled: enabled && Boolean(warehouseCode && skuCode && fromEpoch >= 1 && toEpoch >= 1),
  })
}

export function useInventoryCostAdjustmentList(filters?: {
  warehouseCode?: string
  skuCode?: string
  adjustmentType?: string
  periodKey?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "adjustments", filters ?? {}],
    fetcher: (page, size) => listInventoryCostAdjustments(page, size, filters),
  })
}

export function useCostAccountingPeriods() {
  return useQuery({
    queryKey: ["inventory-cost", "periods"],
    queryFn: () => listCostAccountingPeriods(),
  })
}

export function useInventoryCostAuditList(filters?: {
  warehouseCode?: string
  skuCode?: string
  actionType?: string
}) {
  return usePagedQuery({
    queryKey: ["inventory-cost", "audits", filters ?? {}],
    fetcher: (page, size) => listInventoryCostAudits(page, size, filters),
  })
}

export function useVerifyAuditChain(warehouseCode: string, skuCode: string, enabled = false) {
  return useQuery({
    queryKey: ["inventory-cost", "verify-chain", warehouseCode, skuCode],
    queryFn: () => verifyInventoryCostAuditChain(warehouseCode, skuCode),
    enabled: enabled && Boolean(warehouseCode && skuCode),
  })
}
