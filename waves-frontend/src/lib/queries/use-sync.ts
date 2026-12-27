import {
  type BatchReplayPayload,
  type ExternalDocumentFilters,
  getPublishMetadata,
  getSyncStatus,
  listExternalOrders,
  listExternalProducts,
  listFulfillmentWritebacks,
  listInventoryReportRecords,
  listInventoryReportStates,
  listMockPlatformStocks,
  listOrderCancels,
  listProductPublishes,
  listSyncCapabilities,
  replayExternalOrder,
  replayExternalOrdersBatch,
  replayExternalProduct,
  replayExternalProductsBatch,
  retryFulfillmentWriteback,
  retryOrderCancel,
  retryProductPublish,
  triggerPlatformSync,
  triggerProductSync,
} from "@/lib/api/sync"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type {
  InventoryReportStatus,
  ProductPublishRecordStatus,
  SalesPlatform,
  WritebackStatus,
} from "@/lib/schemas/sync"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useSyncStatus(autoRefresh = true) {
  return useQuery({
    queryKey: ["order-sync", "status"],
    queryFn: () => getSyncStatus(),
    refetchInterval: autoRefresh ? 5000 : false,
  })
}

export function useSyncCapabilities() {
  return useQuery({
    queryKey: ["order-sync", "capabilities"],
    queryFn: () => listSyncCapabilities(),
  })
}

export function useTriggerPlatformSync() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (platform: SalesPlatform) => triggerPlatformSync(platform),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "status"] }),
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-orders"] }),
        queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      ])
    },
  })
}

export function useTriggerProductSync() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: () => triggerProductSync(),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-products"] }),
        queryClient.invalidateQueries({ queryKey: ["goods"] }),
      ])
    },
  })
}

export function useExternalOrders(
  page: number,
  size: number,
  filters: ExternalDocumentFilters,
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "external-orders", { page, size, ...filters }],
    queryFn: () => listExternalOrders(page, size, filters),
    enabled,
  })
}

export function useReplayExternalOrder() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, forceReplay = true }: { id: number; forceReplay?: boolean }) =>
      replayExternalOrder(id, forceReplay),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-orders"] }),
        queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      ])
    },
  })
}

export function useReplayExternalOrdersBatch() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (payload: BatchReplayPayload) => replayExternalOrdersBatch(payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-orders"] }),
        queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      ])
    },
  })
}

export function useExternalProducts(
  page: number,
  size: number,
  filters: ExternalDocumentFilters,
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "external-products", { page, size, ...filters }],
    queryFn: () => listExternalProducts(page, size, filters),
    enabled,
  })
}

export function useReplayExternalProduct() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ id, forceReplay = true }: { id: number; forceReplay?: boolean }) =>
      replayExternalProduct(id, forceReplay),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-products"] }),
        queryClient.invalidateQueries({ queryKey: ["goods"] }),
      ])
    },
  })
}

export function useReplayExternalProductsBatch() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (payload: BatchReplayPayload) => replayExternalProductsBatch(payload),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "external-products"] }),
        queryClient.invalidateQueries({ queryKey: ["goods"] }),
      ])
    },
  })
}

export function useFulfillmentWritebacks(
  page: number,
  size: number,
  filters: {
    shopCode?: string
    status?: WritebackStatus
    packageCode?: string
    salesOrderCode?: string
  },
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "fulfillment-writebacks", { page, size, ...filters }],
    queryFn: () => listFulfillmentWritebacks(page, size, filters),
    enabled,
  })
}

export function useRetryFulfillmentWriteback() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (packageCode: string) => retryFulfillmentWriteback(packageCode),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["order-sync", "fulfillment-writebacks"] })
    },
  })
}

export function useOrderCancels(
  page: number,
  size: number,
  filters: { shopCode?: string; status?: WritebackStatus; salesOrderCode?: string },
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "order-cancels", { page, size, ...filters }],
    queryFn: () => listOrderCancels(page, size, filters),
    enabled,
  })
}

export function useRetryOrderCancel() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (salesOrderCode: string) => retryOrderCancel(salesOrderCode),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["order-sync", "order-cancels"] })
    },
  })
}

export function useInventoryReportStates(
  page: number,
  size: number,
  filters: { shopCode?: string; platformSku?: string; salesPlatform?: SalesPlatform },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "order-sync",
      "inventory-reports",
      "states",
      {
        page,
        size,
        shopCode: filters.shopCode ?? "",
        platformSku: filters.platformSku ?? "",
        salesPlatform: filters.salesPlatform ?? "",
      },
    ],
    queryFn: () => listInventoryReportStates(page, size, filters),
    enabled,
  })
}

export function useInventoryReportRecords(
  filters: { shopCode?: string; platformSku?: string; status?: InventoryReportStatus },
  enabled = true,
) {
  return usePagedQuery({
    queryKey: [
      "order-sync",
      "inventory-reports",
      "records",
      {
        shopCode: filters.shopCode ?? "",
        platformSku: filters.platformSku ?? "",
        status: filters.status ?? "",
      },
    ],
    fetcher: (page, size) => listInventoryReportRecords(page, size, filters),
    enabled,
  })
}

export function useMockPlatformStocks(
  filters?: { shopCode?: string; platformSku?: string },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "order-sync",
      "inventory-reports",
      "mock-platform-stock",
      {
        shopCode: filters?.shopCode ?? "",
        platformSku: filters?.platformSku ?? "",
      },
    ],
    queryFn: () => listMockPlatformStocks(filters),
    enabled,
  })
}

export function usePublishMetadata(
  shopCode: string | undefined,
  salesPlatform?: SalesPlatform,
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "publish-metadata", shopCode ?? "", salesPlatform ?? ""],
    queryFn: () => getPublishMetadata(shopCode as string, salesPlatform, false),
    enabled: enabled && Boolean(shopCode?.trim()),
    staleTime: 30_000,
  })
}

export function useProductPublishes(
  page: number,
  size: number,
  filters: { shopCode?: string; spuCode?: string; status?: ProductPublishRecordStatus },
  enabled = true,
) {
  return useQuery({
    queryKey: ["order-sync", "product-publishes", { page, size, ...filters }],
    queryFn: () => listProductPublishes(page, size, filters),
    enabled,
  })
}

export function useRetryProductPublish() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (publishRequestId: string) => retryProductPublish(publishRequestId),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "product-publishes"] }),
        queryClient.invalidateQueries({ queryKey: ["spu-listing"] }),
      ])
    },
  })
}
