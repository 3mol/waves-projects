import { type SalesPlatform, type SyncStatusMap, SyncStatusMapSchema } from "@/lib/schemas/sync"
import { z } from "zod"
import { apiGet, apiPost } from "./client"

export function getSyncStatus(): Promise<SyncStatusMap> {
  return apiGet("/sync/status", SyncStatusMapSchema)
}

export function triggerPlatformSync(platform: SalesPlatform): Promise<number> {
  return apiPost(`/sync/trigger/${encodeURIComponent(platform)}`, z.number())
}
