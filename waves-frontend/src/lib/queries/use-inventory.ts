import { useQuery } from "@tanstack/react-query"
import {
  listInventory,
  listWarehouses,
  listInventoryTransactions,
  listInboundOrders,
  getInboundOrder,
  listOutboundOrders,
  getOutboundOrder,
} from "@/lib/api/inventory"

export function useInventoryList() {
  return useQuery({
    queryKey: ["inventory", "list"],
    queryFn: listInventory,
  })
}

export function useWarehouseList() {
  return useQuery({
    queryKey: ["warehouse", "list"],
    queryFn: listWarehouses,
  })
}

export function useInventoryTransactionList() {
  return useQuery({
    queryKey: ["inventory", "transactions"],
    queryFn: listInventoryTransactions,
  })
}

export function useInboundOrderList() {
  return useQuery({
    queryKey: ["inbound-orders", "list"],
    queryFn: listInboundOrders,
  })
}

export function useInboundOrder(code: string) {
  return useQuery({
    queryKey: ["inbound-orders", code],
    queryFn: () => getInboundOrder(code),
    enabled: !!code,
  })
}

export function useOutboundOrderList() {
  return useQuery({
    queryKey: ["outbound-orders", "list"],
    queryFn: listOutboundOrders,
  })
}

export function useOutboundOrder(code: string) {
  return useQuery({
    queryKey: ["outbound-orders", code],
    queryFn: () => getOutboundOrder(code),
    enabled: !!code,
  })
}
