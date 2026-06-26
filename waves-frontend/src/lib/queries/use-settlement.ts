import { useQuery } from "@tanstack/react-query"
import {
  getSettlementOrder,
  listSettlementOrders,
  listSettlementItems,
  listPayments,
} from "@/lib/api/settlement"

export function useSettlementOrderList() {
  return useQuery({
    queryKey: ["settlement-order", "list"],
    queryFn: listSettlementOrders,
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
  return useQuery({
    queryKey: ["settlement-item", "list"],
    queryFn: listSettlementItems,
  })
}

export function usePaymentList() {
  return useQuery({
    queryKey: ["payment", "list"],
    queryFn: listPayments,
  })
}
