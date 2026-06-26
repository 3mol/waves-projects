import { apiGet } from "./client"
import {
  InventoryListSchema,
  WarehouseListSchema,
  type InventoryResponse,
  type WarehouseResponse,
} from "@/lib/schemas/inventory"

export function listInventory(): Promise<InventoryResponse[]> {
  return apiGet("/inventory", InventoryListSchema)
}

export function getInventory(
  warehouseCode: string,
  skuCode: string,
): Promise<InventoryResponse> {
  return apiGet(
    `/inventory/${warehouseCode}/${skuCode}`,
    // schema imported lazily to avoid cycle
    InventoryListSchema.element,
  )
}

export function listWarehouses(): Promise<WarehouseResponse[]> {
  return apiGet("/warehouse", WarehouseListSchema)
}
