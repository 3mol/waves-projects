import type { Page } from "@/lib/schemas/common"
import {
  InventoryReportRecordPageSchema,
  type InventoryReportRecordResponse,
  InventoryReportStatePageSchema,
  type InventoryReportStateResponse,
  type InventoryReportStatus,
  type MockPlatformStockResponse,
  MockPlatformStockResponseSchema,
  type SalesPlatform,
  type SyncStatusMap,
  SyncStatusMapSchema,
} from "@/lib/schemas/sync"
import { z } from "zod"
import { apiGet, apiPost } from "./client"

export function getSyncStatus(): Promise<SyncStatusMap> {
  return apiGet("/sync/status", SyncStatusMapSchema)
}

export function triggerPlatformSync(platform: SalesPlatform): Promise<number> {
  return apiPost(`/sync/trigger/${encodeURIComponent(platform)}`, z.number())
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
