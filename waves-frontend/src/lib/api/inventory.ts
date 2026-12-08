import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type AdjustmentRequest,
  CentralInventoryPageSchema,
  type CentralInventoryResponse,
  type ChannelReconcileRequest,
  type ChannelReconcileResponse,
  ChannelReconcileResponseSchema,
  type ConfirmPartialRequest,
  type CreateInboundOrderRequest,
  type CreateOutboundOrderRequest,
  type CreateWarehouseRequest,
  type CrossPoolOverlapWarning,
  CrossPoolOverlapWarningSchema,
  InboundOrderPageSchema,
  type InboundOrderResponse,
  InboundOrderResponseSchema,
  InventoryPageSchema,
  type InventoryResponse,
  InventoryResponseSchema,
  type InventoryTransaction,
  InventoryTransactionPageSchema,
  LogicalInventoryFlowPageSchema,
  type LogicalInventoryFlowResponse,
  LogicalInventoryPageSchema,
  type LogicalInventoryResponse,
  OutboundOrderPageSchema,
  type OutboundOrderResponse,
  OutboundOrderResponseSchema,
  type QualityRequest,
  type SellableInventoryQueryResponse,
  SellableInventoryQueryResponseSchema,
  type ShopInventoryRuleResponse,
  ShopInventoryRuleResponseSchema,
  type ShopSkuInventoryRuleResponse,
  ShopSkuInventoryRuleResponseSchema,
  type UpdateWarehouseRequest,
  type UpsertShopInventoryRuleRequest,
  type UpsertShopSkuInventoryRuleRequest,
  WarehousePageSchema,
  type WarehouseResponse,
  WarehouseResponseSchema,
} from "@/lib/schemas/inventory"
import { z } from "zod"
import { apiDelete, apiGet, apiPost, apiPut } from "./client"

export function listInventory(page = 0, size = 20): Promise<Page<InventoryResponse>> {
  return apiGet(`/inventory?page=${page}&size=${size}`, InventoryPageSchema)
}

export function getInventory(warehouseCode: string, skuCode: string): Promise<InventoryResponse> {
  return apiGet(`/inventory/${warehouseCode}/${skuCode}`, InventoryResponseSchema)
}

export function qualityHold(body: QualityRequest): Promise<null> {
  return apiPost("/inventory/quality-hold", z.null(), body)
}

export function qualityRelease(body: QualityRequest): Promise<null> {
  return apiPost("/inventory/quality-release", z.null(), body)
}

export function adjustInventory(body: AdjustmentRequest): Promise<null> {
  return apiPost("/inventory/adjustment", z.null(), body)
}

export function listWarehouses(
  page = 0,
  size = 20,
  type?: string,
  countryCode?: string,
  regionCode?: string,
): Promise<Page<WarehouseResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (type) qs.set("type", type)
  if (countryCode) qs.set("countryCode", countryCode)
  if (regionCode) qs.set("regionCode", regionCode)
  return apiGet(`/warehouse?${qs}`, WarehousePageSchema)
}

export function createWarehouse(body: CreateWarehouseRequest): Promise<WarehouseResponse> {
  return apiPost("/warehouse", WarehouseResponseSchema, body)
}

export function updateWarehouseByCode(
  code: string,
  body: UpdateWarehouseRequest,
): Promise<WarehouseResponse> {
  return apiPut(`/warehouse/code/${encodeURIComponent(code)}`, WarehouseResponseSchema, body)
}

export function listInventoryTransactions(
  page = 0,
  size = 20,
): Promise<Page<InventoryTransaction>> {
  return apiGet(`/inventory/transaction?page=${page}&size=${size}`, InventoryTransactionPageSchema)
}

export function listInboundOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<InboundOrderResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  for (const s of statuses ?? []) qs.append("status", s)
  return apiGet(`/inbound-order?${qs}`, InboundOrderPageSchema)
}

export function getInboundOrderStats(): Promise<StatusStats> {
  return apiGet("/inbound-order/stats", StatusStatsSchema)
}

export function createInboundOrder(body: CreateInboundOrderRequest): Promise<InboundOrderResponse> {
  return apiPost("/inbound-order", InboundOrderResponseSchema, body)
}

export function getInboundOrder(code: string): Promise<InboundOrderResponse> {
  return apiGet(`/inbound-order/code/${encodeURIComponent(code)}`, InboundOrderResponseSchema)
}

export function confirmInboundOrder(code: string): Promise<InboundOrderResponse> {
  return apiPut(
    `/inbound-order/code/${encodeURIComponent(code)}/confirm`,
    InboundOrderResponseSchema,
  )
}

export function listOutboundOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<OutboundOrderResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  for (const s of statuses ?? []) qs.append("status", s)
  return apiGet(`/outbound-order?${qs}`, OutboundOrderPageSchema)
}

export function getOutboundOrderStats(): Promise<StatusStats> {
  return apiGet("/outbound-order/stats", StatusStatsSchema)
}

export function createOutboundOrder(
  body: CreateOutboundOrderRequest,
): Promise<OutboundOrderResponse> {
  return apiPost("/outbound-order", OutboundOrderResponseSchema, body)
}

export function getOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiGet(`/outbound-order/code/${encodeURIComponent(code)}`, OutboundOrderResponseSchema)
}

export function confirmOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiPut(
    `/outbound-order/code/${encodeURIComponent(code)}/confirm`,
    OutboundOrderResponseSchema,
  )
}

export function confirmPartialOutboundOrder(
  code: string,
  body: ConfirmPartialRequest,
): Promise<OutboundOrderResponse> {
  return apiPut(
    `/outbound-order/code/${encodeURIComponent(code)}/confirm-partial`,
    OutboundOrderResponseSchema,
    body,
  )
}

export function cancelOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiPut(
    `/outbound-order/code/${encodeURIComponent(code)}/cancel`,
    OutboundOrderResponseSchema,
  )
}

export function listShopInventoryRules(): Promise<ShopInventoryRuleResponse[]> {
  return apiGet("/inventory/shop-rules", z.array(ShopInventoryRuleResponseSchema))
}

export function getShopInventoryRule(shopCode: string): Promise<ShopInventoryRuleResponse> {
  return apiGet(
    `/inventory/shop-rules/${encodeURIComponent(shopCode)}`,
    ShopInventoryRuleResponseSchema,
  )
}

export function upsertShopInventoryRule(
  shopCode: string,
  body: UpsertShopInventoryRuleRequest,
): Promise<ShopInventoryRuleResponse> {
  return apiPut(
    `/inventory/shop-rules/${encodeURIComponent(shopCode)}`,
    ShopInventoryRuleResponseSchema,
    body,
  )
}

export function listShopSkuInventoryRules(
  shopCode?: string,
  skuCode?: string,
): Promise<ShopSkuInventoryRuleResponse[]> {
  const qs = new URLSearchParams()
  if (shopCode?.trim()) qs.set("shopCode", shopCode.trim())
  if (skuCode?.trim()) qs.set("skuCode", skuCode.trim())
  const suffix = qs.toString() ? `?${qs}` : ""
  return apiGet(`/inventory/shop-sku-rules${suffix}`, z.array(ShopSkuInventoryRuleResponseSchema))
}

export function upsertShopSkuInventoryRule(
  shopCode: string,
  skuCode: string,
  body: UpsertShopSkuInventoryRuleRequest,
): Promise<ShopSkuInventoryRuleResponse> {
  return apiPut(
    `/inventory/shop-sku-rules/${encodeURIComponent(shopCode)}/${encodeURIComponent(skuCode)}`,
    ShopSkuInventoryRuleResponseSchema,
    body,
  )
}

export function deleteShopSkuInventoryRule(shopCode: string, skuCode: string): Promise<null> {
  return apiDelete(
    `/inventory/shop-sku-rules/${encodeURIComponent(shopCode)}/${encodeURIComponent(skuCode)}`,
    z.null(),
  )
}

export function listCentralInventory(
  page = 0,
  size = 20,
  filters?: { skuCode?: string; warehouseRegions?: string[]; warehouseCodes?: string[] },
): Promise<Page<CentralInventoryResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  for (const r of filters?.warehouseRegions ?? []) {
    if (r.trim()) qs.append("warehouseRegions", r.trim())
  }
  for (const w of filters?.warehouseCodes ?? []) {
    if (w.trim()) qs.append("warehouseCodes", w.trim())
  }
  return apiGet(`/inventory/channel/central?${qs}`, CentralInventoryPageSchema)
}

export function listLogicalInventory(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; skuCode?: string; scopeKey?: string },
): Promise<Page<LogicalInventoryResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.scopeKey?.trim()) qs.set("scopeKey", filters.scopeKey.trim())
  return apiGet(`/inventory/channel/logical?${qs}`, LogicalInventoryPageSchema)
}

export function listLogicalInventoryFlows(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; skuCode?: string },
): Promise<Page<LogicalInventoryFlowResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  return apiGet(`/inventory/channel/logical/flows?${qs}`, LogicalInventoryFlowPageSchema)
}

export function listCrossPoolOverlaps(): Promise<CrossPoolOverlapWarning[]> {
  return apiGet("/inventory/channel/overlaps", z.array(CrossPoolOverlapWarningSchema))
}

export function listSellableInventory(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; skuCode?: string; platformSku?: string },
): Promise<SellableInventoryQueryResponse> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.skuCode?.trim()) qs.set("skuCode", filters.skuCode.trim())
  if (filters?.platformSku?.trim()) qs.set("platformSku", filters.platformSku.trim())
  return apiGet(`/inventory/channel/sellable?${qs}`, SellableInventoryQueryResponseSchema)
}

export function reconcileChannelInventory(
  body: ChannelReconcileRequest = {},
): Promise<ChannelReconcileResponse> {
  return apiPost("/inventory/channel/reconcile", ChannelReconcileResponseSchema, body)
}
