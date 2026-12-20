import {
  getStatsFulfillment,
  getStatsInventoryValuation,
  getStatsOverview,
  getStatsShops,
  getStatsTopSkus,
  getStatsTrends,
  triggerStatsRebuild,
} from "@/lib/api/stats"
import type { StatsSkuDimension, StatsSkuSort } from "@/lib/schemas/stats"
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useStatsOverview(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: ["stats", "overview", from, to],
    queryFn: () => getStatsOverview(from, to),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useStatsTrends(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: ["stats", "trends", from, to],
    queryFn: () => getStatsTrends(from, to),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useStatsShops(from: string, to: string, salesPlatform?: string, enabled = true) {
  return useQuery({
    queryKey: ["stats", "shops", from, to, salesPlatform ?? "ALL"],
    queryFn: () => getStatsShops({ from, to, salesPlatform }),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useStatsTopSkus(
  params: {
    from: string
    to: string
    dimension: StatsSkuDimension
    sort: StatsSkuSort
    limit?: number
  },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "stats",
      "skus-top",
      params.from,
      params.to,
      params.dimension,
      params.sort,
      params.limit ?? 20,
    ],
    queryFn: () => getStatsTopSkus(params),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useStatsInventoryValuation(
  params: { warehouseCode?: string; page?: number; size?: number },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "stats",
      "inventory-valuation",
      params.warehouseCode ?? "ALL",
      params.page ?? 0,
      params.size ?? 20,
    ],
    queryFn: () => getStatsInventoryValuation(params),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useStatsFulfillment(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: ["stats", "fulfillment", from, to],
    queryFn: () => getStatsFulfillment(from, to),
    placeholderData: keepPreviousData,
    enabled,
  })
}

export function useTriggerStatsRebuild() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (payload?: { fromDate?: string; toDate?: string }) => triggerStatsRebuild(payload),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["stats"] })
    },
  })
}
