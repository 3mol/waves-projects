import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type AddSkusToDraftPoolRequest,
  type AddSkusToDraftPoolResponse,
  AddSkusToDraftPoolResponseSchema,
  type ConfirmPurchaseDraftRequest,
  type ConfirmPurchaseDraftResponse,
  ConfirmPurchaseDraftResponseSchema,
  type CreatePurchaseCostChargeRequest,
  type CreatePurchaseOrderRequest,
  type CreatePurchaseOrdersFromSkusRequest,
  type CreatePurchaseOrdersFromSkusResponse,
  CreatePurchaseOrdersFromSkusResponseSchema,
  type CreatePurchasePriceAdjustmentRequest,
  type CreatePurchaseReturnRequest,
  type CreateReceiveOrderRequest,
  type CreateSupplierRequest,
  type PreviewPurchaseCostChargeRequest,
  type PurchaseCostChargeAllocationPreviewResponse,
  PurchaseCostChargeAllocationPreviewResponseSchema,
  PurchaseCostChargePageSchema,
  type PurchaseCostChargeResponse,
  PurchaseCostChargeResponseSchema,
  type PurchaseDraftConfirmPreviewResponse,
  PurchaseDraftConfirmPreviewResponseSchema,
  PurchaseDraftPoolPageSchema,
  type PurchaseDraftPoolResponse,
  PurchaseDraftPoolResponseSchema,
  type PurchaseDraftPoolStatsResponse,
  PurchaseDraftPoolStatsResponseSchema,
  type PurchaseDraftPoolStatus,
  PurchaseOrderPageSchema,
  type PurchaseOrderResponse,
  PurchaseOrderResponseSchema,
  PurchasePriceAdjustmentPageSchema,
  type PurchasePriceAdjustmentResponse,
  PurchasePriceAdjustmentResponseSchema,
  PurchaseReturnPageSchema,
  type PurchaseReturnResponse,
  PurchaseReturnResponseSchema,
  type PurchaseSummaryAnalysis,
  PurchaseSummaryAnalysisSchema,
  ReceiveOrderPageSchema,
  type ReceiveOrderResponse,
  ReceiveOrderResponseSchema,
  type ReversePurchaseCostChargeRequest,
  type SkuPurchaseAnalysis,
  SkuPurchaseAnalysisListSchema,
  type SkuQuoteBatchResponse,
  SkuQuoteBatchResponseSchema,
  type SkuQuoteItemRequest,
  SkuSupplierListSchema,
  type SkuSupplierResponse,
  SkuSupplierResponseSchema,
  SupplierPageSchema,
  type SupplierPurchaseAnalysis,
  SupplierPurchaseAnalysisListSchema,
  type SupplierResponse,
  SupplierResponseSchema,
  type UpdatePurchaseOrderRequest,
  type UpdateSupplierRequest,
  type UpsertSkuSupplierRequest,
} from "@/lib/schemas/purchase"
import { z } from "zod"
import { apiDelete, apiGet, apiPost, apiPut } from "./client"

const DeletedResponseSchema = z.object({ deleted: z.boolean() }).strict()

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

// ---- SKU 货源绑定与自动采购 ----

export function listSkuSuppliersBySku(skuCode: string): Promise<SkuSupplierResponse[]> {
  return apiGet(
    `/supplier/sku-bindings/by-sku/${encodeURIComponent(skuCode)}`,
    SkuSupplierListSchema,
  )
}

export function listSkuSuppliersBySupplier(supplierCode: string): Promise<SkuSupplierResponse[]> {
  return apiGet(
    `/supplier/sku-bindings/by-supplier/${encodeURIComponent(supplierCode)}`,
    SkuSupplierListSchema,
  )
}

export function upsertSkuSupplier(body: UpsertSkuSupplierRequest): Promise<SkuSupplierResponse> {
  return apiPost("/supplier/sku-bindings", SkuSupplierResponseSchema, body)
}

export function setDefaultSkuSupplier(id: number): Promise<SkuSupplierResponse> {
  return apiPut(`/supplier/sku-bindings/${id}/default`, SkuSupplierResponseSchema)
}

export function deleteSkuSupplier(id: number): Promise<{ deleted: boolean }> {
  return apiDelete(`/supplier/sku-bindings/${id}`, DeletedResponseSchema)
}

export function quoteSkuSuppliers(items: SkuQuoteItemRequest[]): Promise<SkuQuoteBatchResponse> {
  return apiPost("/supplier/sku-bindings/quote", SkuQuoteBatchResponseSchema, { items })
}

export function createPurchaseOrdersFromSkus(
  body: CreatePurchaseOrdersFromSkusRequest,
): Promise<CreatePurchaseOrdersFromSkusResponse> {
  return apiPost("/purchase-order/from-skus", CreatePurchaseOrdersFromSkusResponseSchema, body)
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

// ---- 采购附加费用与价差调账 ----

export function listPurchaseCostCharges(
  page = 0,
  size = 20,
  params?: { purchaseOrderCode?: string; status?: string },
): Promise<Page<PurchaseCostChargeResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.purchaseOrderCode?.trim())
    qs.set("purchaseOrderCode", params.purchaseOrderCode.trim())
  if (params?.status?.trim()) qs.set("status", params.status.trim())
  return apiGet(`/purchase-cost/charges?${qs}`, PurchaseCostChargePageSchema)
}

export function previewPurchaseCostCharge(
  body: PreviewPurchaseCostChargeRequest,
): Promise<PurchaseCostChargeAllocationPreviewResponse> {
  return apiPost(
    "/purchase-cost/charges/preview",
    PurchaseCostChargeAllocationPreviewResponseSchema,
    body,
  )
}

export function createPurchaseCostCharge(
  body: CreatePurchaseCostChargeRequest,
): Promise<PurchaseCostChargeResponse> {
  return apiPost("/purchase-cost/charges", PurchaseCostChargeResponseSchema, body)
}

export function postPurchaseCostCharge(chargeCode: string): Promise<PurchaseCostChargeResponse> {
  return apiPost(
    `/purchase-cost/charges/code/${encodeURIComponent(chargeCode)}/post`,
    PurchaseCostChargeResponseSchema,
  )
}

export function reversePurchaseCostCharge(
  chargeCode: string,
  body: ReversePurchaseCostChargeRequest,
): Promise<PurchaseCostChargeResponse> {
  return apiPost(
    `/purchase-cost/charges/code/${encodeURIComponent(chargeCode)}/reverse`,
    PurchaseCostChargeResponseSchema,
    body,
  )
}

export function listPurchasePriceAdjustments(
  page = 0,
  size = 20,
  params?: { purchaseOrderCode?: string; receiveOrderCode?: string; status?: string },
): Promise<Page<PurchasePriceAdjustmentResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.purchaseOrderCode?.trim())
    qs.set("purchaseOrderCode", params.purchaseOrderCode.trim())
  if (params?.receiveOrderCode?.trim()) qs.set("receiveOrderCode", params.receiveOrderCode.trim())
  if (params?.status?.trim()) qs.set("status", params.status.trim())
  return apiGet(`/purchase-cost/adjustments?${qs}`, PurchasePriceAdjustmentPageSchema)
}

export function createPurchasePriceAdjustment(
  body: CreatePurchasePriceAdjustmentRequest,
): Promise<PurchasePriceAdjustmentResponse> {
  return apiPost("/purchase-cost/adjustments", PurchasePriceAdjustmentResponseSchema, body)
}

export function postPurchasePriceAdjustment(
  adjustmentCode: string,
): Promise<PurchasePriceAdjustmentResponse> {
  return apiPost(
    `/purchase-cost/adjustments/code/${encodeURIComponent(adjustmentCode)}/post`,
    PurchasePriceAdjustmentResponseSchema,
  )
}

export function cancelPurchasePriceAdjustment(
  adjustmentCode: string,
): Promise<PurchasePriceAdjustmentResponse> {
  return apiPost(
    `/purchase-cost/adjustments/code/${encodeURIComponent(adjustmentCode)}/cancel`,
    PurchasePriceAdjustmentResponseSchema,
  )
}

// ---- 采购草稿池（自动合单 + 全仓可用库存告警确认） ----

export function listPurchaseDraftPools(
  page = 0,
  size = 20,
  params?: { status?: PurchaseDraftPoolStatus; supplierCode?: string; keyword?: string },
): Promise<Page<PurchaseDraftPoolResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.status) qs.set("status", params.status)
  if (params?.supplierCode?.trim()) qs.set("supplierCode", params.supplierCode.trim())
  if (params?.keyword?.trim()) qs.set("keyword", params.keyword.trim())
  return apiGet(`/purchase-order/draft-pool?${qs}`, PurchaseDraftPoolPageSchema)
}

export function getPurchaseDraftPoolStats(): Promise<PurchaseDraftPoolStatsResponse> {
  return apiGet("/purchase-order/draft-pool/stats", PurchaseDraftPoolStatsResponseSchema)
}

export function getPurchaseDraftPool(draftCode: string): Promise<PurchaseDraftPoolResponse> {
  return apiGet(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}`,
    PurchaseDraftPoolResponseSchema,
  )
}

export function previewPurchaseDraftPoolConfirm(
  draftCode: string,
  respectMoq = true,
): Promise<PurchaseDraftConfirmPreviewResponse> {
  return apiGet(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}/confirm-preview?respectMoq=${respectMoq}`,
    PurchaseDraftConfirmPreviewResponseSchema,
  )
}

export function addSkusToDraftPool(
  body: AddSkusToDraftPoolRequest,
): Promise<AddSkusToDraftPoolResponse> {
  return apiPost("/purchase-order/draft-pool/add-skus", AddSkusToDraftPoolResponseSchema, body)
}

export function updateDraftPoolItemQuantity(
  draftCode: string,
  skuCode: string,
  plannedQuantity: number,
): Promise<PurchaseDraftPoolResponse> {
  return apiPut(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}/items/${encodeURIComponent(skuCode)}`,
    PurchaseDraftPoolResponseSchema,
    { plannedQuantity },
  )
}

export function removeDraftPoolItem(
  draftCode: string,
  skuCode: string,
): Promise<PurchaseDraftPoolResponse> {
  return apiDelete(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}/items/${encodeURIComponent(skuCode)}`,
    PurchaseDraftPoolResponseSchema,
  )
}

export function confirmPurchaseDraftPool(
  draftCode: string,
  body: ConfirmPurchaseDraftRequest,
): Promise<ConfirmPurchaseDraftResponse> {
  return apiPost(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}/confirm`,
    ConfirmPurchaseDraftResponseSchema,
    body,
  )
}

export function discardPurchaseDraftPool(
  draftCode: string,
  remark = "",
): Promise<PurchaseDraftPoolResponse> {
  return apiPut(
    `/purchase-order/draft-pool/${encodeURIComponent(draftCode)}/discard`,
    PurchaseDraftPoolResponseSchema,
    { remark },
  )
}
