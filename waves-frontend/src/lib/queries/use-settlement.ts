import {
  getSettlementOrder,
  listPayments,
  listSettlementItems,
  listSettlementOrders,
} from "@/lib/api/settlement"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useSettlementOrderList() {
  return usePagedQuery({
    queryKey: "settlement-order",
    fetcher: (page, size) => listSettlementOrders(page, size),
  })
}

export function useSettlementOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["settlement-order", "detail", code],
    queryFn: () => getSettlementOrder(code as string),
    enabled: !!code,
  })
}

export function useSettlementItemList() {
  return usePagedQuery({
    queryKey: "settlement-item",
    fetcher: (page, size) => listSettlementItems(page, size),
  })
}

export function usePaymentList() {
  return usePagedQuery({
    queryKey: "payment",
    fetcher: (page, size) => listPayments(page, size),
  })
}
