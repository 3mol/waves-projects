import { getTransferOrder, listTransferOrders } from "@/lib/api/transfer"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useTransferOrderList() {
  return usePagedQuery({
    queryKey: "transfer-order",
    fetcher: (page, size) => listTransferOrders(page, size),
  })
}

export function useTransferOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-order", "detail", code],
    queryFn: () => getTransferOrder(code as string),
    enabled: !!code,
  })
}
