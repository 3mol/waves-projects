import { listSkus } from "@/lib/api/goods"
import {
  getInboundOrder,
  getInboundOrderStats,
  getOutboundOrder,
  getOutboundOrderStats,
  listCentralInventory,
  listCrossPoolOverlaps,
  listInboundOrders,
  listInventory,
  listInventoryTransactions,
  listLogicalInventory,
  listLogicalInventoryFlows,
  listOutboundOrders,
  listSellableInventory,
  listShopInventoryRules,
  listShopSkuInventoryRules,
  listWarehouses,
  reconcileChannelInventory,
} from "@/lib/api/inventory"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { ChannelReconcileRequest } from "@/lib/schemas/inventory"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useInventoryList() {
  return usePagedQuery({
    queryKey: ["inventory"],
    fetcher: (page, size) => listInventory(page, size),
  })
}

export function useWarehouseList(type?: string) {
  const key = type ? (["warehouse", { type }] as const) : (["warehouse"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listWarehouses(page, size, type),
  })
}

/** 弹窗/选择器拉取全量仓库选项，不受当前页面 URL 分页参数影响。 */
export function useWarehouseOptions(enabled = true) {
  return useQuery({
    queryKey: ["warehouse", "options"],
    queryFn: () => listWarehouses(0, 100),
    enabled,
  })
}

/** 弹窗/选择器拉取 SKU 选项，不受当前页面 URL 分页参数影响。 */
export function useSkuOptions(enabled = true) {
  return useQuery({
    queryKey: ["sku", "options"],
    queryFn: () => listSkus(0, 200),
    enabled,
  })
}

export function useInventoryTransactionList() {
  return usePagedQuery({
    queryKey: ["inventory-transaction"],
    fetcher: (page, size) => listInventoryTransactions(page, size),
  })
}

export function useInboundOrderList(statuses?: string[]) {
  const statusKey = statuses && statuses.length > 0 ? statuses.join(",") : undefined
  const key = statusKey ? (["inbound-order", { statusKey }] as const) : (["inbound-order"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listInboundOrders(page, size, statuses),
  })
}

export function useInboundOrderStats() {
  return useQuery({
    queryKey: ["inbound-order", "stats"],
    queryFn: getInboundOrderStats,
  })
}

export function useInboundOrder(code: string) {
  return useQuery({
    queryKey: ["inbound-order", "detail", code],
    queryFn: () => getInboundOrder(code),
    enabled: !!code,
  })
}

export function useOutboundOrderList(statuses?: string[]) {
  const statusKey = statuses && statuses.length > 0 ? statuses.join(",") : undefined
  const key = statusKey
    ? (["outbound-order", { statusKey }] as const)
    : (["outbound-order"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listOutboundOrders(page, size, statuses),
  })
}

export function useOutboundOrderStats() {
  return useQuery({
    queryKey: ["outbound-order", "stats"],
    queryFn: getOutboundOrderStats,
  })
}

export function useOutboundOrder(code: string) {
  return useQuery({
    queryKey: ["outbound-order", "detail", code],
    queryFn: () => getOutboundOrder(code),
    enabled: !!code,
  })
}

export function useShopInventoryRuleList() {
  return useQuery({
    queryKey: ["inventory-shop-rules"],
    queryFn: () => listShopInventoryRules(),
  })
}

export function useShopSkuInventoryRuleList(shopCode?: string, skuCode?: string, enabled = true) {
  return useQuery({
    queryKey: ["inventory-shop-sku-rules", { shopCode: shopCode ?? "", skuCode: skuCode ?? "" }],
    queryFn: () => listShopSkuInventoryRules(shopCode, skuCode),
    enabled,
  })
}

export function useCrossPoolOverlaps(enabled = true) {
  return useQuery({
    queryKey: ["inventory-channel-overlaps"],
    queryFn: () => listCrossPoolOverlaps(),
    enabled,
  })
}

export function useCentralInventoryList(
  filters: { skuCode?: string; warehouseRegions?: string[]; warehouseCodes?: string[] },
  enabled = true,
) {
  return usePagedQuery({
    queryKey: [
      "inventory-channel-central",
      {
        skuCode: filters.skuCode ?? "",
        regions: (filters.warehouseRegions ?? []).join(","),
        warehouses: (filters.warehouseCodes ?? []).join(","),
      },
    ],
    fetcher: (page, size) => listCentralInventory(page, size, filters),
    enabled,
  })
}

export function useLogicalInventoryList(
  filters: { shopCode?: string; skuCode?: string; scopeKey?: string },
  enabled = true,
) {
  return usePagedQuery({
    queryKey: [
      "inventory-channel-logical",
      {
        shopCode: filters.shopCode ?? "",
        skuCode: filters.skuCode ?? "",
        scopeKey: filters.scopeKey ?? "",
      },
    ],
    fetcher: (page, size) => listLogicalInventory(page, size, filters),
    enabled,
  })
}

export function useLogicalInventoryFlowList(
  page: number,
  size: number,
  filters: { shopCode?: string; skuCode?: string },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "inventory-channel-logical-flows",
      {
        page,
        size,
        shopCode: filters.shopCode ?? "",
        skuCode: filters.skuCode ?? "",
      },
    ],
    queryFn: () => listLogicalInventoryFlows(page, size, filters),
    enabled,
  })
}

export function useSellableInventoryList(
  page: number,
  size: number,
  filters: { shopCode?: string; skuCode?: string; platformSku?: string },
  enabled = true,
) {
  return useQuery({
    queryKey: [
      "inventory-channel-sellable",
      {
        page,
        size,
        shopCode: filters.shopCode ?? "",
        skuCode: filters.skuCode ?? "",
        platformSku: filters.platformSku ?? "",
      },
    ],
    queryFn: () => listSellableInventory(page, size, filters),
    enabled,
  })
}

export function useReconcileChannelInventory() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (request: ChannelReconcileRequest) => reconcileChannelInventory(request),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["inventory-channel-central"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-channel-logical"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-channel-logical-flows"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory-channel-sellable"] }),
        queryClient.invalidateQueries({ queryKey: ["order-sync", "inventory-reports"] }),
      ])
    },
  })
}
