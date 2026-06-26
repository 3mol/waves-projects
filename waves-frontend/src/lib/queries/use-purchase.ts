import { useQuery } from "@tanstack/react-query"
import {
  getPurchaseOrder,
  listPurchaseOrders,
  getReceiveOrder,
  listReceiveOrders,
  listSuppliers,
} from "@/lib/api/purchase"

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

export function useReceiveOrderList() {
  return useQuery({
    queryKey: ["receive-order", "list"],
    queryFn: listReceiveOrders,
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
  return useQuery({
    queryKey: ["supplier", "list"],
    queryFn: listSuppliers,
  })
}
