import {
  getPurchaseAnalysisBySku,
  getPurchaseAnalysisBySupplier,
  getPurchaseAnalysisSummary,
  getPurchaseDraftPoolStats,
  getPurchaseOrder,
  getPurchaseOrderStats,
  getPurchaseReturn,
  getPurchaseReturnStats,
  getReceiveOrder,
  getReceiveOrderStats,
  listPurchaseCostCharges,
  listPurchaseDraftPools,
  listPurchaseOrders,
  listPurchasePriceAdjustments,
  listPurchaseReturns,
  listReceiveOrders,
  listSkuSuppliersBySku,
  listSkuSuppliersBySupplier,
  listSuppliers,
  previewPurchaseDraftPoolConfirm,
} from "@/lib/api/purchase"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { PurchaseDraftPoolStatus } from "@/lib/schemas/purchase"
import { useQuery } from "@tanstack/react-query"

export function usePurchaseOrderList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["purchase-order", "list", statuses ?? []],
    fetcher: (page, size) => listPurchaseOrders(page, size, statuses),
  })
}

export function usePurchaseOrderStats() {
  return useQuery({
    queryKey: ["purchase-order", "stats"],
    queryFn: () => getPurchaseOrderStats(),
  })
}

export function usePurchaseOrderOptions(statuses?: string[], enabled = true) {
  return useQuery({
    queryKey: ["purchase-order", "options", statuses ?? []],
    queryFn: () => listPurchaseOrders(0, 200, statuses),
    select: (p) => p.content,
    enabled,
  })
}

export function usePurchaseOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["purchase-order", "detail", code],
    queryFn: () => getPurchaseOrder(code as string),
    enabled: !!code,
  })
}

export function useReceiveOrderList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["receive-order", "list", statuses ?? []],
    fetcher: (page, size) => listReceiveOrders(page, size, statuses),
  })
}

export function useReceiveOrderStats() {
  return useQuery({
    queryKey: ["receive-order", "stats"],
    queryFn: () => getReceiveOrderStats(),
  })
}

export function useReceiveOrder(code: string) {
  return useQuery({
    queryKey: ["receive-order", "detail", code],
    queryFn: () => getReceiveOrder(code),
    enabled: !!code,
  })
}

export function usePurchaseReturnList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["purchase-return", "list", statuses ?? []],
    fetcher: (page, size) => listPurchaseReturns(page, size, statuses),
  })
}

export function usePurchaseReturnStats() {
  return useQuery({
    queryKey: ["purchase-return", "stats"],
    queryFn: () => getPurchaseReturnStats(),
  })
}

export function usePurchaseReturn(code: string | undefined) {
  return useQuery({
    queryKey: ["purchase-return", "detail", code],
    queryFn: () => getPurchaseReturn(code as string),
    enabled: !!code,
  })
}

export function useSupplierList() {
  return usePagedQuery({
    queryKey: ["supplier", "list"],
    fetcher: (page, size) => listSuppliers(page, size),
  })
}

export function useSupplierOptions(enabled = true) {
  return useQuery({
    queryKey: ["supplier", "options"],
    queryFn: () => listSuppliers(0, 200),
    select: (p) => p.content,
    enabled,
  })
}

export function usePurchaseAnalysisSummary(enabled = true) {
  return useQuery({
    queryKey: ["purchase-analysis", "summary"],
    queryFn: () => getPurchaseAnalysisSummary(),
    enabled,
  })
}

export function usePurchaseAnalysisBySupplier(enabled = true) {
  return useQuery({
    queryKey: ["purchase-analysis", "by-supplier"],
    queryFn: () => getPurchaseAnalysisBySupplier(),
    enabled,
  })
}

export function usePurchaseAnalysisBySku(enabled = true) {
  return useQuery({
    queryKey: ["purchase-analysis", "by-sku"],
    queryFn: () => getPurchaseAnalysisBySku(),
    enabled,
  })
}

export function usePurchaseCostCharges(purchaseOrderCode: string | undefined) {
  return useQuery({
    queryKey: ["purchase-cost-charges", purchaseOrderCode],
    queryFn: () => listPurchaseCostCharges(0, 100, { purchaseOrderCode }),
    select: (p) => p.content,
    enabled: Boolean(purchaseOrderCode),
  })
}

export function usePurchasePriceAdjustments(purchaseOrderCode: string | undefined) {
  return useQuery({
    queryKey: ["purchase-price-adjustments", purchaseOrderCode],
    queryFn: () => listPurchasePriceAdjustments(0, 100, { purchaseOrderCode }),
    select: (p) => p.content,
    enabled: Boolean(purchaseOrderCode),
  })
}

export function useSkuSuppliersBySku(skuCode: string | undefined, enabled = true) {
  return useQuery({
    queryKey: ["sku-supplier", "by-sku", skuCode],
    queryFn: () => listSkuSuppliersBySku(skuCode as string),
    enabled: enabled && Boolean(skuCode?.trim()),
  })
}

export function useSkuSuppliersBySupplier(supplierCode: string | undefined, enabled = true) {
  return useQuery({
    queryKey: ["sku-supplier", "by-supplier", supplierCode],
    queryFn: () => listSkuSuppliersBySupplier(supplierCode as string),
    enabled: enabled && Boolean(supplierCode?.trim()),
  })
}

export function usePurchaseDraftPoolList(params?: {
  status?: PurchaseDraftPoolStatus
  keyword?: string
}) {
  return usePagedQuery({
    queryKey: ["purchase-draft-pool", "list", params?.status ?? "ALL", params?.keyword ?? ""],
    fetcher: (page, size) => listPurchaseDraftPools(page, size, params),
  })
}

export function usePurchaseDraftPoolStats() {
  return useQuery({
    queryKey: ["purchase-draft-pool", "stats"],
    queryFn: () => getPurchaseDraftPoolStats(),
  })
}

export function usePurchaseDraftPoolConfirmPreview(
  draftCode: string | undefined,
  respectMoq: boolean,
  enabled = true,
) {
  return useQuery({
    queryKey: ["purchase-draft-pool", "confirm-preview", draftCode, respectMoq],
    queryFn: () => previewPurchaseDraftPoolConfirm(draftCode as string, respectMoq),
    enabled: enabled && Boolean(draftCode),
    staleTime: 0,
  })
}
