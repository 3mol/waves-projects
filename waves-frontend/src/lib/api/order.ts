import type { Page } from "@/lib/schemas/common"
import {
  FulfillmentOrderPageSchema,
  type FulfillmentOrderResponse,
  FulfillmentOrderResponseSchema,
  PackagePageSchema,
  type PackageResponse,
  PackageResponseSchema,
  SalesOrderPageSchema,
  type SalesOrderResponse,
  SalesOrderResponseSchema,
} from "@/lib/schemas/order"
import { apiGet } from "./client"

export function listSalesOrders(page = 0, size = 20): Promise<Page<SalesOrderResponse>> {
  return apiGet(`/sales-order?page=${page}&size=${size}`, SalesOrderPageSchema)
}

export function getSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiGet(`/sales-order/code/${code}`, SalesOrderResponseSchema)
}

export function listFulfillmentOrders(
  page = 0,
  size = 20,
): Promise<Page<FulfillmentOrderResponse>> {
  return apiGet(`/fulfillment-order?page=${page}&size=${size}`, FulfillmentOrderPageSchema)
}

export function getFulfillmentOrder(code: string): Promise<FulfillmentOrderResponse> {
  return apiGet(`/fulfillment-order/code/${code}`, FulfillmentOrderResponseSchema)
}

export function listPackages(page = 0, size = 20): Promise<Page<PackageResponse>> {
  return apiGet(`/package?page=${page}&size=${size}`, PackagePageSchema)
}

export function getPackage(code: string): Promise<PackageResponse> {
  return apiGet(`/package/code/${code}`, PackageResponseSchema)
}
