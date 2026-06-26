import { useQuery } from "@tanstack/react-query"
import { listInventory, listWarehouses } from "@/lib/api/inventory"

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
