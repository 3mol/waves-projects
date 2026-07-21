import {
  getPurchaseOrder,
  getReceiveOrder,
  listPurchaseOrders,
  listReceiveOrders,
  listSuppliers,
} from "@/lib/api/purchase"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function usePurchaseOrderList() {
  return usePagedQuery({
    queryKey: "purchase-order",
    fetcher: (page, size) => listPurchaseOrders(page, size),
  })
}

export function usePurchaseOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["purchase-order", "detail", code],
    queryFn: () => getPurchaseOrder(code as string),
    enabled: !!code,
  })
}

export function useReceiveOrderList() {
  return usePagedQuery({
    queryKey: "receive-order",
    fetcher: (page, size) => listReceiveOrders(page, size),
  })
}

export function useReceiveOrder(code: string) {
  return useQuery({
    queryKey: ["receive-order", code],
    queryFn: () => getReceiveOrder(code),
    enabled: !!code,
  })
}

export function useSupplierList() {
  return usePagedQuery({
    queryKey: "supplier",
    fetcher: (page, size) => listSuppliers(page, size),
  })
}
