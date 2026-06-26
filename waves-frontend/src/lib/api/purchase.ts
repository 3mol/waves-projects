import { apiGet } from "./client"
import {
  PurchaseOrderListSchema,
  type PurchaseOrderResponse,
} from "@/lib/schemas/purchase"

export function listPurchaseOrders(): Promise<PurchaseOrderResponse[]> {
  return apiGet("/purchase-order", PurchaseOrderListSchema)
}

export function getPurchaseOrder(code: string): Promise<PurchaseOrderResponse> {
  return apiGet(`/purchase-order/code/${code}`, PurchaseOrderListSchema.element)
}
