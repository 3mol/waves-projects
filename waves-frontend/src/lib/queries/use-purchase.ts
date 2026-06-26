import { useQuery } from "@tanstack/react-query"
import { getPurchaseOrder, listPurchaseOrders } from "@/lib/api/purchase"

export function usePurchaseOrderList() {
  return useQuery({
    queryKey: ["purchase-order", "list"],
    queryFn: listPurchaseOrders,
  })
}

export function usePurchaseOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["purchase-order", "detail", code],
    queryFn: () => getPurchaseOrder(code as string),
    enabled: !!code,
  })
}
