import { apiGet } from "./client"
import {
  PurchaseOrderListSchema,
  ReceiveOrderListSchema,
  SupplierListSchema,
  type PurchaseOrderResponse,
  type ReceiveOrderResponse,
  type SupplierResponse,
} from "@/lib/schemas/purchase"

export function listPurchaseOrders(): Promise<PurchaseOrderResponse[]> {
  return apiGet("/purchase-order", PurchaseOrderListSchema)
}

export function getPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiGet(`/purchase-order/code/${code}`, PurchaseOrderListSchema.element)
}

export function listReceiveOrders(): Promise<ReceiveOrderResponse[]> {
  return apiGet("/receive-order", ReceiveOrderListSchema)
}

export function getReceiveOrder(code: string): Promise<ReceiveOrderResponse> {
  return apiGet(`/receive-order/code/${code}`, ReceiveOrderListSchema.element)
}

export function listSuppliers(): Promise<SupplierResponse[]> {
  return apiGet("/supplier", SupplierListSchema)
}
