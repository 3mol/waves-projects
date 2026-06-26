import { apiGet } from "./client"
import {
  SalesOrderListSchema,
  type SalesOrderResponse,
} from "@/lib/schemas/order"

export function listSalesOrders(): Promise<SalesOrderResponse[]> {
  return apiGet("/sales-order", SalesOrderListSchema)
}

export function getSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiGet(`/sales-order/code/${code}`, SalesOrderListSchema.element)
}
