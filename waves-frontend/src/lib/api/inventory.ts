import type { Page } from "@/lib/schemas/common"
import {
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
  WarehousePageSchema,
  type WarehouseResponse,
} from "@/lib/schemas/inventory"
import { apiGet, apiPut } from "./client"

export function listInventory(page = 0, size = 20): Promise<Page<InventoryResponse>> {
  return apiGet(`/inventory?page=${page}&size=${size}`, InventoryPageSchema)
}

export function getInventory(warehouseCode: string, skuCode: string): Promise<InventoryResponse> {
  return apiGet(`/inventory/${warehouseCode}/${skuCode}`, InventoryResponseSchema)
}

export function listWarehouses(page = 0, size = 20): Promise<Page<WarehouseResponse>> {
  return apiGet(`/warehouse?page=${page}&size=${size}`, WarehousePageSchema)
}

export function listInventoryTransactions(
  page = 0,
  size = 20,
): Promise<Page<InventoryTransaction>> {
  return apiGet(`/inventory/transaction?page=${page}&size=${size}`, InventoryTransactionPageSchema)
}

export function listInboundOrders(page = 0, size = 20): Promise<Page<InboundOrderResponse>> {
  return apiGet(`/inbound-order?page=${page}&size=${size}`, InboundOrderPageSchema)
}

export function getInboundOrder(code: string): Promise<InboundOrderResponse> {
  return apiGet(`/inbound-order/code/${code}`, InboundOrderResponseSchema)
}

export function confirmInboundOrder(code: string): Promise<InboundOrderResponse> {
  return apiPut(`/inbound-order/code/${code}/confirm`, InboundOrderResponseSchema)
}

export function listOutboundOrders(page = 0, size = 20): Promise<Page<OutboundOrderResponse>> {
  return apiGet(`/outbound-order?page=${page}&size=${size}`, OutboundOrderPageSchema)
}

export function getOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiGet(`/outbound-order/code/${code}`, OutboundOrderResponseSchema)
}

export function confirmOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiPut(`/outbound-order/code/${code}/confirm`, OutboundOrderResponseSchema)
}

export function confirmPartialOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiPut(`/outbound-order/code/${code}/confirm-partial`, OutboundOrderResponseSchema)
}

export function cancelOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiPut(`/outbound-order/code/${code}/cancel`, OutboundOrderResponseSchema)
}
