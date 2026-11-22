import {
  type SettlementItemListParams,
  type SettlementOrderListParams,
  getSettlementOrder,
  getSettlementOrderStats,
  listPayments,
  listSettlementItems,
  listSettlementOrders,
} from "@/lib/api/settlement"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useSettlementOrderList(params?: SettlementOrderListParams) {
  return usePagedQuery({
    queryKey: ["settlement-order", "list", params ?? {}],
    fetcher: (page, size) => listSettlementOrders(page, size, params),
  })
}

export function useSettlementOrderStats() {
  return useQuery({
    queryKey: ["settlement-order", "stats"],
    queryFn: () => getSettlementOrderStats(),
  })
}

export function useSettlementOrderOptions(enabled = true) {
  return useQuery({
    queryKey: ["settlement-order", "options"],
    queryFn: () => listSettlementOrders(0, 100),
    select: (p) => p.content,
    enabled,
  })
}

export function useSettlementOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["settlement-order", "detail", code],
    queryFn: () => getSettlementOrder(code as string),
    enabled: !!code,
  })
}

export function useSettlementItemList(params?: SettlementItemListParams) {
  return usePagedQuery({
    queryKey: ["settlement-item", "list", params ?? {}],
    fetcher: (page, size) => listSettlementItems(page, size, params),
  })
}

export function usePaymentList() {
  return usePagedQuery({
    queryKey: ["payment", "list"],
    fetcher: (page, size) => listPayments(page, size),
  })
}
