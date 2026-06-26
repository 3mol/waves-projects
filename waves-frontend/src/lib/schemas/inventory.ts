import { z } from "zod"

export const WarehouseResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  name: z.string(),
  address: z.string(),
  type: z.string(),
  status: z.number(),
})
export type WarehouseResponse = z.infer<typeof WarehouseResponseSchema>

export const InventoryResponseSchema = z.object({
  id: z.number().nullable(),
  warehouseCode: z.string(),
  skuCode: z.string(),
  availableQty: z.number(),
  lockedQty: z.number(),
  inTransitQty: z.number(),
  unavailableQty: z.number(),
  totalQty: z.number(),
})
export type InventoryResponse = z.infer<typeof InventoryResponseSchema>

export const WarehouseListSchema = z.array(WarehouseResponseSchema)
export const InventoryListSchema = z.array(InventoryResponseSchema)

// 用于详情页（占用）
export const InventoryTxSchema = z.object({
  id: z.number(),
  warehouseCode: z.string(),
  skuCode: z.string(),
  beforeQty: z.number(),
  changeQty: z.number(),
  afterQty: z.number(),
  type: z.string(),
  referenceCode: z.string().optional(),
  referenceType: z.string().optional(),
})
export type InventoryTx = z.infer<typeof InventoryTxSchema>
