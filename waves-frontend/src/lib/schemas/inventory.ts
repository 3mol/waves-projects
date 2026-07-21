import { z } from "zod"
import {
  InboundOrderStatusSchema,
  InboundSourceTypeSchema,
  InventoryQtyTypeSchema,
  InventoryTxTypeSchema,
  OutboundOrderStatusSchema,
  OutboundSourceTypeSchema,
  pageSchema,
} from "./common"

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
export const WarehousePageSchema = pageSchema(WarehouseResponseSchema)
export const InventoryListSchema = z.array(InventoryResponseSchema)
export const InventoryPageSchema = pageSchema(InventoryResponseSchema)

// 库存流水
export const InventoryTransactionSchema = z.object({
  id: z.number().nullable(),
  warehouseCode: z.string(),
  skuCode: z.string(),
  txType: InventoryTxTypeSchema,
  qtyType: InventoryQtyTypeSchema,
  quantity: z.number(),
  balanceBefore: z.number(),
  balanceAfter: z.number(),
  referenceCode: z.string(),
  referenceType: z.string(),
  createdAt: z.string(),
})
export type InventoryTransaction = z.infer<typeof InventoryTransactionSchema>
export const InventoryTransactionListSchema = z.array(InventoryTransactionSchema)
export const InventoryTransactionPageSchema = pageSchema(InventoryTransactionSchema)

// 入库单
export const InboundOrderItemSchema = z.object({
  skuCode: z.string(),
  quantity: z.number(),
})
export const InboundOrderResponseSchema = z.object({
  id: z.number().nullable(),
  inboundOrderCode: z.string(),
  warehouseCode: z.string(),
  sourceType: InboundSourceTypeSchema,
  sourceCode: z.string(),
  status: InboundOrderStatusSchema,
  items: z.array(InboundOrderItemSchema),
})
export type InboundOrderResponse = z.infer<typeof InboundOrderResponseSchema>
export const InboundOrderListSchema = z.array(InboundOrderResponseSchema)
export const InboundOrderPageSchema = pageSchema(InboundOrderResponseSchema)

// 出库单
export const OutboundOrderItemSchema = z.object({
  skuCode: z.string(),
  quantity: z.number(),
  confirmedQuantity: z.number(),
})
export const OutboundOrderResponseSchema = z.object({
  id: z.number().nullable(),
  outboundOrderCode: z.string(),
  warehouseCode: z.string(),
  sourceType: OutboundSourceTypeSchema,
  sourceCode: z.string(),
  status: OutboundOrderStatusSchema,
  items: z.array(OutboundOrderItemSchema),
})
export type OutboundOrderResponse = z.infer<typeof OutboundOrderResponseSchema>
export const OutboundOrderListSchema = z.array(OutboundOrderResponseSchema)
export const OutboundOrderPageSchema = pageSchema(OutboundOrderResponseSchema)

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
