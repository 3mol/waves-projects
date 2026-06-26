import { useQuery } from "@tanstack/react-query"
import {
  getSalesOrder,
  listSalesOrders,
  getFulfillmentOrder,
  listFulfillmentOrders,
  getPackage,
  listPackages,
} from "@/lib/api/order"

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

export function useFulfillmentOrderList() {
  return useQuery({
    queryKey: ["fulfillment-order", "list"],
    queryFn: listFulfillmentOrders,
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
  return useQuery({
    queryKey: ["package", "list"],
    queryFn: listPackages,
  })
}

export function usePackage(code: string) {
  return useQuery({
    queryKey: ["package", code],
    queryFn: () => getPackage(code),
    enabled: !!code,
  })
}
