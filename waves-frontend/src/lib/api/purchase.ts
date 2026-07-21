import type { Page } from "@/lib/schemas/common"
import {
  PurchaseOrderPageSchema,
  type PurchaseOrderResponse,
  PurchaseOrderResponseSchema,
  ReceiveOrderPageSchema,
  type ReceiveOrderResponse,
  ReceiveOrderResponseSchema,
  SupplierPageSchema,
  type SupplierResponse,
} from "@/lib/schemas/purchase"
import { apiGet } from "./client"

export function listPurchaseOrders(page = 0, size = 20): Promise<Page<PurchaseOrderResponse>> {
  return apiGet(`/purchase-order?page=${page}&size=${size}`, PurchaseOrderPageSchema)
}

export function getPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiGet(`/purchase-order/code/${code}`, PurchaseOrderResponseSchema)
}

export function listReceiveOrders(page = 0, size = 20): Promise<Page<ReceiveOrderResponse>> {
  return apiGet(`/receive-order?page=${page}&size=${size}`, ReceiveOrderPageSchema)
}

export function getReceiveOrder(code: string): Promise<ReceiveOrderResponse> {
  return apiGet(`/receive-order/code/${code}`, ReceiveOrderResponseSchema)
}

export function listSuppliers(page = 0, size = 20): Promise<Page<SupplierResponse>> {
  return apiGet(`/supplier?page=${page}&size=${size}`, SupplierPageSchema)
}
