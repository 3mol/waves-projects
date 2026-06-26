import { apiGet } from "./client"
import {
  InventoryListSchema,
  WarehouseListSchema,
  InventoryTransactionListSchema,
  InboundOrderListSchema,
  OutboundOrderListSchema,
  type InventoryResponse,
  type WarehouseResponse,
  type InventoryTransaction,
  type InboundOrderResponse,
  type OutboundOrderResponse,
} from "@/lib/schemas/inventory"

export function listInventory(): Promise<InventoryResponse[]> {
  return apiGet("/inventory", InventoryListSchema)
}

export function getInventory(
  warehouseCode: string,
  skuCode: string,
): Promise<InventoryResponse> {
  return apiGet(
    `/inventory/${warehouseCode}/${skuCode}`,
    InventoryListSchema.element,
  )
}

export function listWarehouses(): Promise<WarehouseResponse[]> {
  return apiGet("/warehouse", WarehouseListSchema)
}

export function listInventoryTransactions(): Promise<InventoryTransaction[]> {
  return apiGet("/inventory/transaction", InventoryTransactionListSchema)
}

export function listInboundOrders(): Promise<InboundOrderResponse[]> {
  return apiGet("/inbound-order", InboundOrderListSchema)
}

export function getInboundOrder(code: string): Promise<InboundOrderResponse> {
  return apiGet(`/inbound-order/code/${code}`, InboundOrderListSchema.element)
}

export function listOutboundOrders(): Promise<OutboundOrderResponse[]> {
  return apiGet("/outbound-order", OutboundOrderListSchema)
}

export function getOutboundOrder(code: string): Promise<OutboundOrderResponse> {
  return apiGet(`/outbound-order/code/${code}`, OutboundOrderListSchema.element)
}
