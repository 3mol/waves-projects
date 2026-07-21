import {
  getFulfillmentOrder,
  getPackage,
  getSalesOrder,
  listFulfillmentOrders,
  listPackages,
  listSalesOrders,
} from "@/lib/api/order"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useSalesOrderList() {
  return usePagedQuery({
    queryKey: "sales-order",
    fetcher: (page, size) => listSalesOrders(page, size),
  })
}

export function useSalesOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["sales-order", "detail", code],
    queryFn: () => getSalesOrder(code as string),
    enabled: !!code,
  })
}

export function useFulfillmentOrderList() {
  return usePagedQuery({
    queryKey: "fulfillment-order",
    fetcher: (page, size) => listFulfillmentOrders(page, size),
  })
}

export function useFulfillmentOrder(code: string) {
  return useQuery({
    queryKey: ["fulfillment-order", code],
    queryFn: () => getFulfillmentOrder(code),
    enabled: !!code,
  })
}

export function usePackageList() {
  return usePagedQuery({
    queryKey: "package",
    fetcher: (page, size) => listPackages(page, size),
  })
}

export function usePackage(code: string) {
  return useQuery({
    queryKey: ["package", code],
    queryFn: () => getPackage(code),
    enabled: !!code,
  })
}
