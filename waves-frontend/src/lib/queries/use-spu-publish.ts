import {
  type SpuListingFilters,
  listSpuListings,
  listSpuPublishLogs,
  precheckSpuListing,
  prepareSpuListing,
  publishSpuListing,
  saveSpuListingDraft,
  syncSpuListingSkus,
  unpublishSpuListing,
} from "@/lib/api/spu-publish"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { PrecheckChannelSnapshot, SaveSpuListingRequest } from "@/lib/schemas/spu-publish"
import type { SalesPlatform } from "@/lib/schemas/sync"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useSpuListingList(filters?: SpuListingFilters) {
  return usePagedQuery({
    queryKey: [
      "spu-listing",
      "list",
      {
        shopCode: filters?.shopCode ?? "",
        spuCode: filters?.spuCode ?? "",
        publishStatus: filters?.publishStatus ?? "",
      },
    ],
    fetcher: (page, size) => listSpuListings(page, size, filters),
  })
}

export function useSpuListingsBySpu(spuCode: string | undefined) {
  return useQuery({
    queryKey: ["spu-listing", "by-spu", spuCode ?? ""],
    queryFn: () => listSpuListings(0, 50, { spuCode }),
    enabled: Boolean(spuCode?.trim()),
    select: (page) => page.content,
  })
}

export function useSpuListingPrepare(
  spuCode: string | undefined,
  shopCode: string | undefined,
  salesPlatform?: SalesPlatform,
) {
  return useQuery({
    queryKey: ["spu-listing", "prepare", spuCode ?? "", shopCode ?? "", salesPlatform ?? ""],
    queryFn: () => prepareSpuListing(spuCode as string, shopCode as string, salesPlatform),
    enabled: Boolean(spuCode?.trim()) && Boolean(shopCode?.trim()),
    refetchInterval: (query) => (query.state.data?.publishStatus === "PUBLISHING" ? 2000 : false),
  })
}

export function useSpuPublishLogs(listingId: number | null | undefined, polling = false) {
  return useQuery({
    queryKey: ["spu-listing", "logs", listingId ?? null],
    queryFn: () => listSpuPublishLogs(listingId as number),
    enabled: listingId != null,
    refetchInterval: polling ? 2000 : false,
  })
}

export function useSaveSpuListingDraft() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, body }: { id: number; body: SaveSpuListingRequest }) =>
      saveSpuListingDraft(id, body),
    onSuccess: async (data) => {
      queryClient.setQueryData(["spu-listing", "prepare", data.spuCode, data.shopCode, ""], data)
      await queryClient.invalidateQueries({ queryKey: ["spu-listing", "list"] })
      await queryClient.invalidateQueries({ queryKey: ["spu-listing", "by-spu", data.spuCode] })
    },
  })
}

export function useSyncSpuListingSkus() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => syncSpuListingSkus(id),
    onSuccess: async (data) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "prepare", data.spuCode] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "list"] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "by-spu", data.spuCode] }),
        queryClient.invalidateQueries({ queryKey: ["sku"] }),
      ])
    },
  })
}

export function usePrecheckSpuListing() {
  return useMutation({
    mutationFn: ({
      id,
      channelSnapshot,
    }: {
      id: number
      channelSnapshot?: PrecheckChannelSnapshot | null
    }) => precheckSpuListing(id, channelSnapshot),
  })
}

export function usePublishSpuListing() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({
      id,
      channelSnapshot,
    }: {
      id: number
      channelSnapshot?: PrecheckChannelSnapshot | null
    }) => publishSpuListing(id, channelSnapshot),
    onSuccess: async (data) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "prepare", data.spuCode] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", data.id] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "list"] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "by-spu", data.spuCode] }),
      ])
    },
  })
}

export function useUnpublishSpuListing() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => unpublishSpuListing(id),
    onSuccess: async (data) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "prepare", data.spuCode] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "logs", data.id] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "list"] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing", "by-spu", data.spuCode] }),
      ])
    },
  })
}
