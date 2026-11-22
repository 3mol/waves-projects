import { z } from "zod"
import {
  InboundOrderStatusSchema,
  InboundSourceTypeSchema,
  InventoryQtyTypeSchema,
  InventoryTxTypeSchema,
  OutboundOrderStatusSchema,
  OutboundSourceTypeSchema,
  WarehouseTypeSchema,
  pageSchema,
} from "./common"

export const WarehouseResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    address: z.string(),
    type: WarehouseTypeSchema,
    status: z.number(),
  })
  .strict()
export type WarehouseResponse = z.infer<typeof WarehouseResponseSchema>

export type CreateWarehouseRequest = {
  code: string
  name: string
  address: string
  type: z.infer<typeof WarehouseTypeSchema>
}

export type UpdateWarehouseRequest = {
  name: string
  address: string
  type: z.infer<typeof WarehouseTypeSchema>
  status: number
}

export const InventoryResponseSchema = z
  .object({
    id: z.number().nullable(),
    warehouseCode: z.string(),
    skuCode: z.string(),
    availableQty: z.number(),
    lockedQty: z.number(),
    inTransitQty: z.number(),
    unavailableQty: z.number(),
    totalQty: z.number(),
  })
  .strict()
export type InventoryResponse = z.infer<typeof InventoryResponseSchema>

export type QualityRequest = {
  warehouseCode: string
  skuCode: string
  quantity: number
  referenceCode: string
  referenceType: string
}

export type AdjustmentRequest = {
  warehouseCode: string
  skuCode: string
  qtyType: z.infer<typeof InventoryQtyTypeSchema>
  quantity: number
  referenceCode: string
  referenceType: string
}

export const WarehousePageSchema = pageSchema(WarehouseResponseSchema)
export const InventoryPageSchema = pageSchema(InventoryResponseSchema)

// 库存流水
export const InventoryTransactionSchema = z
  .object({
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
  .strict()
export type InventoryTransaction = z.infer<typeof InventoryTransactionSchema>
export const InventoryTransactionPageSchema = pageSchema(InventoryTransactionSchema)

// 入库单
export const InboundOrderItemSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export const InboundOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    inboundOrderCode: z.string(),
    warehouseCode: z.string(),
    sourceType: InboundSourceTypeSchema,
    sourceCode: z.string(),
    status: InboundOrderStatusSchema,
    items: z.array(InboundOrderItemSchema),
  })
  .strict()
export type InboundOrderResponse = z.infer<typeof InboundOrderResponseSchema>
export const InboundOrderPageSchema = pageSchema(InboundOrderResponseSchema)

export type CreateInboundOrderRequest = {
  inboundOrderCode: string
  warehouseCode: string
  sourceType: z.infer<typeof InboundSourceTypeSchema>
  sourceCode: string
  items: { skuCode: string; quantity: number }[]
}

// 出库单
export const OutboundOrderItemSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    confirmedQuantity: z.number(),
  })
  .strict()
export const OutboundOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    outboundOrderCode: z.string(),
    warehouseCode: z.string(),
    sourceType: OutboundSourceTypeSchema,
    sourceCode: z.string(),
    status: OutboundOrderStatusSchema,
    items: z.array(OutboundOrderItemSchema),
  })
  .strict()
export type OutboundOrderResponse = z.infer<typeof OutboundOrderResponseSchema>
export const OutboundOrderPageSchema = pageSchema(OutboundOrderResponseSchema)

export type CreateOutboundOrderRequest = {
  outboundOrderCode: string
  warehouseCode: string
  sourceType: z.infer<typeof OutboundSourceTypeSchema>
  sourceCode: string
  items: { skuCode: string; quantity: number }[]
}

export type ConfirmPartialRequest = {
  items: { skuCode: string; quantity: number }[]
}
