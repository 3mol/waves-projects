import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type CreatePurchaseOrderRequest,
  type CreatePurchaseReturnRequest,
  type CreateReceiveOrderRequest,
  type CreateSupplierRequest,
  PurchaseOrderPageSchema,
  type PurchaseOrderResponse,
  PurchaseOrderResponseSchema,
  PurchaseReturnPageSchema,
  type PurchaseReturnResponse,
  PurchaseReturnResponseSchema,
  type PurchaseSummaryAnalysis,
  PurchaseSummaryAnalysisSchema,
  ReceiveOrderPageSchema,
  type ReceiveOrderResponse,
  ReceiveOrderResponseSchema,
  type SkuPurchaseAnalysis,
  SkuPurchaseAnalysisListSchema,
  SupplierPageSchema,
  type SupplierPurchaseAnalysis,
  SupplierPurchaseAnalysisListSchema,
  type SupplierResponse,
  SupplierResponseSchema,
  type UpdatePurchaseOrderRequest,
  type UpdateSupplierRequest,
} from "@/lib/schemas/purchase"
import { apiGet, apiPost, apiPut } from "./client"

function buildPagedStatusPath(base: string, page: number, size: number, statuses?: string[]) {
  const params = new URLSearchParams({ page: String(page), size: String(size) })
  for (const s of statuses ?? []) {
    params.append("status", s)
  }
  return `${base}?${params.toString()}`
}

// ---- 采购单 ----

export function listPurchaseOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<PurchaseOrderResponse>> {
  return apiGet(
    buildPagedStatusPath("/purchase-order", page, size, statuses),
    PurchaseOrderPageSchema,
  )
}

export function getPurchaseOrderStats(): Promise<StatusStats> {
  return apiGet("/purchase-order/stats", StatusStatsSchema)
}

export function getPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiGet(`/purchase-order/code/${encodeURIComponent(code)}`, PurchaseOrderResponseSchema)
}

export function createPurchaseOrder(
  body: CreatePurchaseOrderRequest,
): Promise<PurchaseOrderResponse> {
  return apiPost("/purchase-order", PurchaseOrderResponseSchema, body)
}

export function updatePurchaseOrderByCode(
  code: string,
  body: UpdatePurchaseOrderRequest,
): Promise<PurchaseOrderResponse> {
  return apiPut(
    `/purchase-order/code/${encodeURIComponent(code)}`,
    PurchaseOrderResponseSchema,
    body,
  )
}

export function submitPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiPut(
    `/purchase-order/code/${encodeURIComponent(code)}/submit`,
    PurchaseOrderResponseSchema,
  )
}

export function confirmPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiPut(
    `/purchase-order/code/${encodeURIComponent(code)}/confirm`,
    PurchaseOrderResponseSchema,
  )
}

export function shipPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiPut(
    `/purchase-order/code/${encodeURIComponent(code)}/ship`,
    PurchaseOrderResponseSchema,
  )
}

export function cancelPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiPut(
    `/purchase-order/code/${encodeURIComponent(code)}/cancel`,
    PurchaseOrderResponseSchema,
  )
}

// ---- 收货单 ----

export function listReceiveOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<ReceiveOrderResponse>> {
  return apiGet(
    buildPagedStatusPath("/receive-order", page, size, statuses),
    ReceiveOrderPageSchema,
  )
}

export function getReceiveOrderStats(): Promise<StatusStats> {
  return apiGet("/receive-order/stats", StatusStatsSchema)
}

export function getReceiveOrder(code: string): Promise<ReceiveOrderResponse> {
  return apiGet(`/receive-order/code/${encodeURIComponent(code)}`, ReceiveOrderResponseSchema)
}

export function createReceiveOrder(body: CreateReceiveOrderRequest): Promise<ReceiveOrderResponse> {
  return apiPost("/receive-order", ReceiveOrderResponseSchema, body)
}

export function confirmReceiveOrder(code: string): Promise<ReceiveOrderResponse> {
  return apiPut(
    `/receive-order/code/${encodeURIComponent(code)}/confirm`,
    ReceiveOrderResponseSchema,
  )
}

// ---- 采购退货 ----

export function listPurchaseReturns(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<PurchaseReturnResponse>> {
  return apiGet(
    buildPagedStatusPath("/purchase-return", page, size, statuses),
    PurchaseReturnPageSchema,
  )
}

export function getPurchaseReturnStats(): Promise<StatusStats> {
  return apiGet("/purchase-return/stats", StatusStatsSchema)
}

export function getPurchaseReturn(code: string): Promise<PurchaseReturnResponse> {
  return apiGet(`/purchase-return/code/${encodeURIComponent(code)}`, PurchaseReturnResponseSchema)
}

export function createPurchaseReturn(
  body: CreatePurchaseReturnRequest,
): Promise<PurchaseReturnResponse> {
  return apiPost("/purchase-return", PurchaseReturnResponseSchema, body)
}

export function submitPurchaseReturn(code: string): Promise<PurchaseReturnResponse> {
  return apiPut(
    `/purchase-return/code/${encodeURIComponent(code)}/submit`,
    PurchaseReturnResponseSchema,
  )
}

export function confirmPurchaseReturn(code: string): Promise<PurchaseReturnResponse> {
  return apiPut(
    `/purchase-return/code/${encodeURIComponent(code)}/confirm`,
    PurchaseReturnResponseSchema,
  )
}

// ---- 供应商 ----

export function listSuppliers(page = 0, size = 20): Promise<Page<SupplierResponse>> {
  return apiGet(`/supplier?page=${page}&size=${size}`, SupplierPageSchema)
}

export function createSupplier(body: CreateSupplierRequest): Promise<SupplierResponse> {
  return apiPost("/supplier", SupplierResponseSchema, body)
}

export function updateSupplierByCode(
  code: string,
  body: UpdateSupplierRequest,
): Promise<SupplierResponse> {
  return apiPut(`/supplier/code/${encodeURIComponent(code)}`, SupplierResponseSchema, body)
}

// ---- 采购成本分析 ----

export function getPurchaseAnalysisSummary(): Promise<PurchaseSummaryAnalysis> {
  return apiGet("/purchase-analysis/summary", PurchaseSummaryAnalysisSchema)
}

export function getPurchaseAnalysisBySupplier(): Promise<SupplierPurchaseAnalysis[]> {
  return apiGet("/purchase-analysis/by-supplier", SupplierPurchaseAnalysisListSchema)
}

export function getPurchaseAnalysisBySku(): Promise<SkuPurchaseAnalysis[]> {
  return apiGet("/purchase-analysis/by-sku", SkuPurchaseAnalysisListSchema)
}
