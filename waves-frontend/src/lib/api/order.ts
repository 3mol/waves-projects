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
import { apiGet, apiPost, apiPut } from "./client"

export function listSalesOrders(page = 0, size = 20): Promise<Page<SalesOrderResponse>> {
  return apiGet(`/sales-order?page=${page}&size=${size}`, SalesOrderPageSchema)
}

export function getSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiGet(`/sales-order/code/${code}`, SalesOrderResponseSchema)
}

export function confirmSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiPut(`/sales-order/code/${code}/confirm`, SalesOrderResponseSchema)
}

export function cancelSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiPut(`/sales-order/code/${code}/cancel`, SalesOrderResponseSchema)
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

export function createFulfillmentOrder(body: {
  fulfillmentOrderCode: string
  salesOrderCode: string
  warehouseCode: string
  items: { skuCode: string; quantity: number }[]
}): Promise<FulfillmentOrderResponse> {
  return apiPost("/fulfillment-order", FulfillmentOrderResponseSchema, body)
}

export function pickFulfillmentOrder(code: string): Promise<FulfillmentOrderResponse> {
  return apiPut(`/fulfillment-order/code/${code}/pick`, FulfillmentOrderResponseSchema)
}

export function cancelFulfillmentOrder(code: string): Promise<FulfillmentOrderResponse> {
  return apiPut(`/fulfillment-order/code/${code}/cancel`, FulfillmentOrderResponseSchema)
}

export function listPackages(page = 0, size = 20): Promise<Page<PackageResponse>> {
  return apiGet(`/package?page=${page}&size=${size}`, PackagePageSchema)
}

export function getPackage(code: string): Promise<PackageResponse> {
  return apiGet(`/package/code/${code}`, PackageResponseSchema)
}

export function createPackage(body: {
  packageCode: string
  fulfillmentOrderCode: string
  items: { skuCode: string; quantity: number }[]
}): Promise<PackageResponse> {
  return apiPost("/package", PackageResponseSchema, body)
}

export function weighPackage(code: string, weight: number): Promise<PackageResponse> {
  return apiPut(`/package/code/${code}/weigh`, PackageResponseSchema, { weight })
}

export function packPackage(code: string): Promise<PackageResponse> {
  return apiPut(`/package/code/${code}/pack`, PackageResponseSchema)
}

export function handoverPackage(
  code: string,
  body: {
    channelCode: string
    destinationCountry: string
    destinationZone: string
    logisticsAttributes?: string[]
  },
): Promise<PackageResponse> {
  return apiPut(`/package/code/${code}/handover`, PackageResponseSchema, body)
}
