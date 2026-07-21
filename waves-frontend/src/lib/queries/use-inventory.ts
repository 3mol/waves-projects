import {
  getInboundOrder,
  getOutboundOrder,
  listInboundOrders,
  listInventory,
  listInventoryTransactions,
  listOutboundOrders,
  listWarehouses,
} from "@/lib/api/inventory"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useInventoryList() {
  return usePagedQuery({
    queryKey: "inventory",
    fetcher: (page, size) => listInventory(page, size),
  })
}

export function useWarehouseList() {
  return usePagedQuery({
    queryKey: "warehouse",
    fetcher: (page, size) => listWarehouses(page, size),
  })
}

export function useInventoryTransactionList() {
  return usePagedQuery({
    queryKey: "inventory-transactions",
    fetcher: (page, size) => listInventoryTransactions(page, size),
  })
}

export function useInboundOrderList() {
  return usePagedQuery({
    queryKey: "inbound-orders",
    fetcher: (page, size) => listInboundOrders(page, size),
  })
}

export function useInboundOrder(code: string) {
  return useQuery({
    queryKey: ["inbound-orders", "detail", code],
    queryFn: () => getInboundOrder(code),
    enabled: !!code,
  })
}

export function useOutboundOrderList() {
  return usePagedQuery({
    queryKey: "outbound-orders",
    fetcher: (page, size) => listOutboundOrders(page, size),
  })
}

export function useOutboundOrder(code: string) {
  return useQuery({
    queryKey: ["outbound-orders", "detail", code],
    queryFn: () => getOutboundOrder(code),
    enabled: !!code,
  })
}
