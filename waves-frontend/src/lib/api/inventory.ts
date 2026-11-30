import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type AdjustmentRequest,
  type ConfirmPartialRequest,
  type CreateInboundOrderRequest,
  type CreateOutboundOrderRequest,
  type CreateWarehouseRequest,
  InboundOrderPageSchema,
  type InboundOrderResponse,
  InboundOrderResponseSchema,
  InventoryPageSchema,
  type InventoryResponse,
  InventoryResponseSchema,
  type InventoryTransaction,
  InventoryTransactionPageSchema,
  OutboundOrderPageSchema,
  type OutboundOrderResponse,
  OutboundOrderResponseSchema,
  type QualityRequest,
  type ShopInventoryRuleResponse,
  ShopInventoryRuleResponseSchema,
  type UpdateWarehouseRequest,
  type UpsertShopInventoryRuleRequest,
  WarehousePageSchema,
  type WarehouseResponse,
  WarehouseResponseSchema,
} from "@/lib/schemas/inventory"
import { z } from "zod"
import { apiGet, apiPost, apiPut } from "./client"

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
