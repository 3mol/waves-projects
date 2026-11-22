import { getSyncStatus, triggerPlatformSync } from "@/lib/api/sync"
import type { SalesPlatform } from "@/lib/schemas/sync"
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
