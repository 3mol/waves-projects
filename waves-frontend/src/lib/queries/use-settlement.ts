import { useQuery } from "@tanstack/react-query"
import { getSettlementOrder, listSettlementOrders } from "@/lib/api/settlement"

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
