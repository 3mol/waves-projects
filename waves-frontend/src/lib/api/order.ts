import { apiGet } from "./client"
import {
  SalesOrderListSchema,
  FulfillmentOrderListSchema,
  PackageListSchema,
  type SalesOrderResponse,
  type FulfillmentOrderResponse,
  type PackageResponse,
} from "@/lib/schemas/order"

export function listSalesOrders(): Promise<SalesOrderResponse[]> {
  return apiGet("/sales-order", SalesOrderListSchema)
}

export function getSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiGet(`/sales-order/code/${code}`, SalesOrderListSchema.element)
}

export function listFulfillmentOrders(): Promise<FulfillmentOrderResponse[]> {
  return apiGet("/fulfillment-order", FulfillmentOrderListSchema)
}

export function getFulfillmentOrder(
  code: string,
): Promise<FulfillmentOrderResponse> {
  return apiGet(
    `/fulfillment-order/code/${code}`,
    FulfillmentOrderListSchema.element,
  )
}

export function listPackages(): Promise<PackageResponse[]> {
  return apiGet("/package", PackageListSchema)
}

export function getPackage(code: string): Promise<PackageResponse> {
  return apiGet(`/package/code/${code}`, PackageListSchema.element)
}
