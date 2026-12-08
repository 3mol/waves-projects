import {
  getSyncStatus,
  listInventoryReportRecords,
  listInventoryReportStates,
  listMockPlatformStocks,
  triggerPlatformSync,
} from "@/lib/api/sync"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { InventoryReportStatus, SalesPlatform } from "@/lib/schemas/sync"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useSyncStatus(autoRefresh = true) {
  return useQuery({
    queryKey: ["order-sync", "status"],
    queryFn: () => getSyncStatus(),
    refetchInterval: autoRefresh ? 5000 : false,
  })
}

export function useTriggerPlatformSync() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (platform: SalesPlatform) => triggerPlatformSync(platform),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["order-sync", "status"] }),
        queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
      ])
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
