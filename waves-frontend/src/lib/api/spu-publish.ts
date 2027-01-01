import type { Page } from "@/lib/schemas/common"
import {
  type PrecheckChannelSnapshot,
  type PublishPrecheckResponse,
  PublishPrecheckResponseSchema,
  type SaveSpuListingRequest,
  SpuChannelListingPageSchema,
  type SpuChannelListingResponse,
  SpuChannelListingResponseSchema,
  type SpuPublishLogResponse,
  SpuPublishLogResponseSchema,
  type SpuPublishStatus,
} from "@/lib/schemas/spu-publish"
import type { SalesPlatform } from "@/lib/schemas/sync"
import { z } from "zod"
import { apiGet, apiPost, apiPut } from "./client"

export interface SpuListingFilters {
  shopCode?: string
  spuCode?: string
  publishStatus?: SpuPublishStatus
}

export function listSpuListings(
  page = 0,
  size = 20,
  filters?: SpuListingFilters,
): Promise<Page<SpuChannelListingResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.spuCode?.trim()) qs.set("spuCode", filters.spuCode.trim())
  if (filters?.publishStatus) qs.set("publishStatus", filters.publishStatus)
  return apiGet(`/goods/spu-listings?${qs.toString()}`, SpuChannelListingPageSchema)
}

export function prepareSpuListing(
  spuCode: string,
  shopCode: string,
  salesPlatform?: SalesPlatform,
): Promise<SpuChannelListingResponse> {
  const qs = new URLSearchParams({ spuCode: spuCode.trim(), shopCode: shopCode.trim() })
  if (salesPlatform) qs.set("salesPlatform", salesPlatform)
  return apiGet(`/goods/spu-listings/prepare?${qs.toString()}`, SpuChannelListingResponseSchema)
}

export function getSpuListing(id: number): Promise<SpuChannelListingResponse> {
  return apiGet(`/goods/spu-listings/${id}`, SpuChannelListingResponseSchema)
}

export function saveSpuListingDraft(
  id: number,
  body: SaveSpuListingRequest,
): Promise<SpuChannelListingResponse> {
  return apiPut(`/goods/spu-listings/${id}`, SpuChannelListingResponseSchema, body)
}

export function syncSpuListingSkus(id: number): Promise<SpuChannelListingResponse> {
  return apiPost(`/goods/spu-listings/${id}/sync-skus`, SpuChannelListingResponseSchema)
}

export function precheckSpuListing(
  id: number,
  channelSnapshot?: PrecheckChannelSnapshot | null,
): Promise<PublishPrecheckResponse> {
  return apiPost(
    `/goods/spu-listings/${id}/precheck`,
    PublishPrecheckResponseSchema,
    channelSnapshot ? { channelSnapshot } : {},
  )
}

export function publishSpuListing(
  id: number,
  channelSnapshot?: PrecheckChannelSnapshot | null,
): Promise<SpuChannelListingResponse> {
  return apiPost(
    `/goods/spu-listings/${id}/publish`,
    SpuChannelListingResponseSchema,
    channelSnapshot ? { channelSnapshot } : {},
  )
}

export function unpublishSpuListing(id: number): Promise<SpuChannelListingResponse> {
  return apiPost(`/goods/spu-listings/${id}/unpublish`, SpuChannelListingResponseSchema)
}

export function listSpuPublishLogs(id: number): Promise<SpuPublishLogResponse[]> {
  return apiGet(`/goods/spu-listings/${id}/logs`, z.array(SpuPublishLogResponseSchema))
}
