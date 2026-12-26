import type { Page } from "@/lib/schemas/common"
import {
  type AdapterCapabilityResponse,
  AdapterCapabilityResponseSchema,
  type DocumentProjectionStatus,
  ExternalOrderDocumentPageSchema,
  type ExternalOrderDocumentResponse,
  ExternalOrderDocumentResponseSchema,
  ExternalProductDocumentPageSchema,
  type ExternalProductDocumentResponse,
  ExternalProductDocumentResponseSchema,
  FulfillmentWritebackPageSchema,
  type FulfillmentWritebackResponse,
  FulfillmentWritebackResponseSchema,
  InventoryReportRecordPageSchema,
  type InventoryReportRecordResponse,
  InventoryReportStatePageSchema,
  type InventoryReportStateResponse,
  type InventoryReportStatus,
  type MockPlatformStockResponse,
  MockPlatformStockResponseSchema,
  OrderCancelWritebackPageSchema,
  type OrderCancelWritebackResponse,
  OrderCancelWritebackResponseSchema,
  ProductPublishRecordPageSchema,
  type ProductPublishRecordResponse,
  ProductPublishRecordResponseSchema,
  type ProductPublishRecordStatus,
  type PublishMetadataResponse,
  PublishMetadataResponseSchema,
  type ReplayResultResponse,
  ReplayResultResponseSchema,
  type SalesPlatform,
  type SyncStatusMap,
  SyncStatusMapSchema,
  type WritebackStatus,
} from "@/lib/schemas/sync"
import { z } from "zod"
import { apiGet, apiPost } from "./client"

export interface ExternalDocumentFilters {
  shopCode?: string
  salesPlatform?: SalesPlatform
  status?: DocumentProjectionStatus
  externalId?: string
}

export interface BatchReplayPayload {
  shopCode?: string
  salesPlatform?: SalesPlatform
  status?: DocumentProjectionStatus
  externalId?: string
  forceReplay?: boolean
  limit?: number
}

export function getSyncStatus(): Promise<SyncStatusMap> {
  return apiGet("/sync/status", SyncStatusMapSchema)
}

export function listSyncCapabilities(): Promise<AdapterCapabilityResponse[]> {
  return apiGet("/sync/capabilities", z.array(AdapterCapabilityResponseSchema))
}

export function triggerPlatformSync(platform: SalesPlatform): Promise<number> {
  return apiPost(`/sync/trigger/${encodeURIComponent(platform)}`, z.number())
}

export function triggerProductSync(): Promise<number> {
  return apiPost("/sync/products/trigger", z.number())
}

export function listExternalOrders(
  page = 0,
  size = 20,
  filters?: ExternalDocumentFilters,
): Promise<Page<ExternalOrderDocumentResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.salesPlatform) qs.set("salesPlatform", filters.salesPlatform)
  if (filters?.status) qs.set("status", filters.status)
  if (filters?.externalId?.trim()) qs.set("externalOrderId", filters.externalId.trim())
  return apiGet(`/sync/external-orders?${qs}`, ExternalOrderDocumentPageSchema)
}

export function replayExternalOrder(
  id: number,
  forceReplay = true,
): Promise<ExternalOrderDocumentResponse> {
  return apiPost(`/sync/external-orders/${id}/replay`, ExternalOrderDocumentResponseSchema, {
    forceReplay,
  })
}

export function replayExternalOrdersBatch(
  payload: BatchReplayPayload,
): Promise<ReplayResultResponse> {
  return apiPost("/sync/external-orders/replay", ReplayResultResponseSchema, payload)
}

export function listExternalProducts(
  page = 0,
  size = 20,
  filters?: ExternalDocumentFilters,
): Promise<Page<ExternalProductDocumentResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.salesPlatform) qs.set("salesPlatform", filters.salesPlatform)
  if (filters?.status) qs.set("status", filters.status)
  if (filters?.externalId?.trim()) qs.set("externalProductId", filters.externalId.trim())
  return apiGet(`/sync/external-products?${qs}`, ExternalProductDocumentPageSchema)
}

export function replayExternalProduct(
  id: number,
  forceReplay = true,
): Promise<ExternalProductDocumentResponse> {
  return apiPost(`/sync/external-products/${id}/replay`, ExternalProductDocumentResponseSchema, {
    forceReplay,
  })
}

export function replayExternalProductsBatch(
  payload: BatchReplayPayload,
): Promise<ReplayResultResponse> {
  return apiPost("/sync/external-products/replay", ReplayResultResponseSchema, payload)
}

export function listFulfillmentWritebacks(
  page = 0,
  size = 20,
  filters?: {
    shopCode?: string
    status?: WritebackStatus
    packageCode?: string
    salesOrderCode?: string
  },
): Promise<Page<FulfillmentWritebackResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.status) qs.set("status", filters.status)
  if (filters?.packageCode?.trim()) qs.set("packageCode", filters.packageCode.trim())
  if (filters?.salesOrderCode?.trim()) qs.set("salesOrderCode", filters.salesOrderCode.trim())
  return apiGet(`/sync/fulfillment-writebacks?${qs}`, FulfillmentWritebackPageSchema)
}

export function retryFulfillmentWriteback(
  packageCode: string,
): Promise<FulfillmentWritebackResponse> {
  return apiPost(
    `/sync/fulfillment-writebacks/${encodeURIComponent(packageCode)}/retry`,
    FulfillmentWritebackResponseSchema,
  )
}

export function listOrderCancels(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; status?: WritebackStatus; salesOrderCode?: string },
): Promise<Page<OrderCancelWritebackResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.status) qs.set("status", filters.status)
  if (filters?.salesOrderCode?.trim()) qs.set("salesOrderCode", filters.salesOrderCode.trim())
  return apiGet(`/sync/order-cancels?${qs}`, OrderCancelWritebackPageSchema)
}

export function retryOrderCancel(salesOrderCode: string): Promise<OrderCancelWritebackResponse> {
  return apiPost(
    `/sync/order-cancels/${encodeURIComponent(salesOrderCode)}/retry`,
    OrderCancelWritebackResponseSchema,
  )
}

export function listInventoryReportStates(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; platformSku?: string; salesPlatform?: SalesPlatform },
): Promise<Page<InventoryReportStateResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.platformSku?.trim()) qs.set("platformSku", filters.platformSku.trim())
  if (filters?.salesPlatform) qs.set("salesPlatform", filters.salesPlatform)
  return apiGet(`/sync/inventory-reports/states?${qs}`, InventoryReportStatePageSchema)
}

export function listInventoryReportRecords(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; platformSku?: string; status?: InventoryReportStatus },
): Promise<Page<InventoryReportRecordResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.platformSku?.trim()) qs.set("platformSku", filters.platformSku.trim())
  if (filters?.status) qs.set("status", filters.status)
  return apiGet(`/sync/inventory-reports/records?${qs}`, InventoryReportRecordPageSchema)
}

export function listMockPlatformStocks(filters?: {
  shopCode?: string
  platformSku?: string
}): Promise<MockPlatformStockResponse[]> {
  const qs = new URLSearchParams()
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.platformSku?.trim()) qs.set("platformSku", filters.platformSku.trim())
  const suffix = qs.toString() ? `?${qs}` : ""
  return apiGet(
    `/sync/inventory-reports/mock-platform-stock${suffix}`,
    z.array(MockPlatformStockResponseSchema),
  )
}

export function getPublishMetadata(
  shopCode: string,
  salesPlatform?: SalesPlatform,
  refresh = false,
): Promise<PublishMetadataResponse> {
  const qs = new URLSearchParams({ shopCode: shopCode.trim(), refresh: String(refresh) })
  if (salesPlatform) qs.set("salesPlatform", salesPlatform)
  return apiGet(`/sync/publish-metadata?${qs.toString()}`, PublishMetadataResponseSchema)
}

export function listProductPublishes(
  page = 0,
  size = 20,
  filters?: { shopCode?: string; spuCode?: string; status?: ProductPublishRecordStatus },
): Promise<Page<ProductPublishRecordResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.spuCode?.trim()) qs.set("spuCode", filters.spuCode.trim())
  if (filters?.status) qs.set("status", filters.status)
  return apiGet(`/sync/product-publishes?${qs.toString()}`, ProductPublishRecordPageSchema)
}

export function retryProductPublish(
  publishRequestId: string,
): Promise<ProductPublishRecordResponse> {
  return apiPost(
    `/sync/product-publishes/${encodeURIComponent(publishRequestId)}/retry`,
    ProductPublishRecordResponseSchema,
  )
}
