import {
  getFulfillmentOrder,
  getFulfillmentOrderStats,
  getPackage,
  getPackageStats,
  getSalesOrder,
  getSalesOrderStats,
  listFulfillmentOrders,
  listFulfillmentsBySalesOrder,
  listPackages,
  listPackagesByFulfillment,
  listSalesOrders,
} from "@/lib/api/order"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useSalesOrderList(statuses?: string[], shopCode?: string) {
  return usePagedQuery({
    queryKey: ["sales-order", "list", statuses ?? [], shopCode ?? ""],
    fetcher: (page, size) => listSalesOrders(page, size, statuses, shopCode),
  })
}

export function useSalesOrderStats() {
  return useQuery({
    queryKey: ["sales-order", "stats"],
    queryFn: () => getSalesOrderStats(),
  })
}

export function useSalesOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["sales-order", "detail", code],
    queryFn: () => getSalesOrder(code as string),
    enabled: !!code,
  })
}

export function useFulfillmentOrderList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["fulfillment-order", "list", statuses ?? []],
    fetcher: (page, size) => listFulfillmentOrders(page, size, statuses),
  })
}

export function useFulfillmentOrderStats() {
  return useQuery({
    queryKey: ["fulfillment-order", "stats"],
    queryFn: () => getFulfillmentOrderStats(),
  })
}

export function useFulfillmentOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["fulfillment-order", "detail", code],
    queryFn: () => getFulfillmentOrder(code as string),
    enabled: !!code,
  })
}

export function useFulfillmentsBySalesOrder(salesOrderCode: string | undefined) {
  return useQuery({
    queryKey: ["fulfillment-order", "by-order", salesOrderCode],
    queryFn: () => listFulfillmentsBySalesOrder(salesOrderCode as string),
    enabled: !!salesOrderCode,
  })
}

export function usePackageList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["package", "list", statuses ?? []],
    fetcher: (page, size) => listPackages(page, size, statuses),
  })
}

export function usePackageStats() {
  return useQuery({
    queryKey: ["package", "stats"],
    queryFn: () => getPackageStats(),
  })
}

export function usePackage(code: string | undefined) {
  return useQuery({
    queryKey: ["package", "detail", code],
    queryFn: () => getPackage(code as string),
    enabled: !!code,
  })
}

export function usePackagesByFulfillment(fulfillmentOrderCode: string | undefined) {
  return useQuery({
    queryKey: ["package", "by-fulfillment", fulfillmentOrderCode],
    queryFn: () => listPackagesByFulfillment(fulfillmentOrderCode as string),
    enabled: !!fulfillmentOrderCode,
  })
}
