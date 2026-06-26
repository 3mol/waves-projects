import { useQuery } from "@tanstack/react-query"
import { getTransferOrder, listTransferOrders } from "@/lib/api/transfer"

export function useTransferOrderList() {
  return useQuery({
    queryKey: ["transfer-order", "list"],
    queryFn: listTransferOrders,
  })
}

export function useTransferOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-order", "detail", code],
    queryFn: () => getTransferOrder(code as string),
    enabled: !!code,
  })
}
