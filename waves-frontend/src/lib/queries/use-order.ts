import { useQuery } from "@tanstack/react-query"
import { getSalesOrder, listSalesOrders } from "@/lib/api/order"

export function useSalesOrderList() {
  return useQuery({
    queryKey: ["sales-order", "list"],
    queryFn: listSalesOrders,
  })
}

export function useSalesOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["sales-order", "detail", code],
    queryFn: () => getSalesOrder(code as string),
    enabled: !!code,
  })
}
