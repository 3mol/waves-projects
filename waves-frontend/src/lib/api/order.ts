import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type CreateSalesOrderRequest,
  FulfillmentOrderListSchema,
  FulfillmentOrderPageSchema,
  type FulfillmentOrderResponse,
  FulfillmentOrderResponseSchema,
  PackageListSchema,
  PackagePageSchema,
  type PackageResponse,
  PackageResponseSchema,
  SalesOrderPageSchema,
  type SalesOrderResponse,
  SalesOrderResponseSchema,
} from "@/lib/schemas/order"
import { apiGet, apiPost, apiPut } from "./client"

function listWithStatusQuery(
  basePath: string,
  page: number,
  size: number,
  statuses?: string[],
  shopCode?: string,
): string {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (statuses?.length) {
    for (const s of statuses) qs.append("status", s)
  }
  if (shopCode?.trim()) {
    qs.set("shopCode", shopCode.trim())
  }
  return `${basePath}?${qs.toString()}`
}

export function listSalesOrders(
  page = 0,
  size = 20,
  statuses?: string[],
  shopCode?: string,
): Promise<Page<SalesOrderResponse>> {
  return apiGet(
    listWithStatusQuery("/sales-order", page, size, statuses, shopCode),
    SalesOrderPageSchema,
  )
}

export function getSalesOrderStats(): Promise<StatusStats> {
  return apiGet("/sales-order/stats", StatusStatsSchema)
}

export function getSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiGet(`/sales-order/code/${encodeURIComponent(code)}`, SalesOrderResponseSchema)
}

export function createSalesOrder(body: CreateSalesOrderRequest): Promise<SalesOrderResponse> {
  return apiPost("/sales-order", SalesOrderResponseSchema, body)
}

export function confirmSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiPut(`/sales-order/code/${encodeURIComponent(code)}/confirm`, SalesOrderResponseSchema)
}

export function cancelSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiPut(`/sales-order/code/${encodeURIComponent(code)}/cancel`, SalesOrderResponseSchema)
}

export function retryMatchSalesOrder(code: string): Promise<SalesOrderResponse> {
  return apiPost(
    `/sales-order/code/${encodeURIComponent(code)}/retry-match`,
    SalesOrderResponseSchema,
  )
}

export function listFulfillmentOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<FulfillmentOrderResponse>> {
  return apiGet(
    listWithStatusQuery("/fulfillment-order", page, size, statuses),
    FulfillmentOrderPageSchema,
  )
}

export function getFulfillmentOrderStats(): Promise<StatusStats> {
  return apiGet("/fulfillment-order/stats", StatusStatsSchema)
}

export function getFulfillmentOrder(code: string): Promise<FulfillmentOrderResponse> {
  return apiGet(
    `/fulfillment-order/code/${encodeURIComponent(code)}`,
    FulfillmentOrderResponseSchema,
  )
}

export function listFulfillmentsBySalesOrder(
  salesOrderCode: string,
): Promise<FulfillmentOrderResponse[]> {
  return apiGet(
    `/fulfillment-order/by-order/${encodeURIComponent(salesOrderCode)}`,
    FulfillmentOrderListSchema,
  )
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
  return apiPut(
    `/fulfillment-order/code/${encodeURIComponent(code)}/pick`,
    FulfillmentOrderResponseSchema,
  )
}

export function cancelFulfillmentOrder(code: string): Promise<FulfillmentOrderResponse> {
  return apiPut(
    `/fulfillment-order/code/${encodeURIComponent(code)}/cancel`,
    FulfillmentOrderResponseSchema,
  )
}

export function listPackages(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<PackageResponse>> {
  return apiGet(listWithStatusQuery("/package", page, size, statuses), PackagePageSchema)
}

export function getPackageStats(): Promise<StatusStats> {
  return apiGet("/package/stats", StatusStatsSchema)
}

export function getPackage(code: string): Promise<PackageResponse> {
  return apiGet(`/package/code/${encodeURIComponent(code)}`, PackageResponseSchema)
}

export function listPackagesByFulfillment(
  fulfillmentOrderCode: string,
): Promise<PackageResponse[]> {
  return apiGet(
    `/package/by-fulfillment/${encodeURIComponent(fulfillmentOrderCode)}`,
    PackageListSchema,
  )
}

export function createPackage(body: {
  packageCode: string
  fulfillmentOrderCode: string
  items: { skuCode: string; quantity: number }[]
}): Promise<PackageResponse> {
  return apiPost("/package", PackageResponseSchema, body)
}

export function weighPackage(code: string, weight: number): Promise<PackageResponse> {
  return apiPut(`/package/code/${encodeURIComponent(code)}/weigh`, PackageResponseSchema, {
    weight,
  })
}

export function packPackage(code: string): Promise<PackageResponse> {
  return apiPut(`/package/code/${encodeURIComponent(code)}/pack`, PackageResponseSchema)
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
  return apiPut(`/package/code/${encodeURIComponent(code)}/handover`, PackageResponseSchema, body)
}
