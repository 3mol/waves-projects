import { z } from "zod"
import { PurchaseOrderStatusSchema, ReceiveOrderStatusSchema, pageSchema } from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const PurchaseOrderItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    unitPrice: BigDecimal,
    receivedQuantity: z.number(),
  })
  .strict()
export type PurchaseOrderItem = z.infer<typeof PurchaseOrderItemResponseSchema>

export const PurchaseOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    purchaseOrderCode: z.string(),
    supplierCode: z.string(),
    status: PurchaseOrderStatusSchema,
    totalAmount: BigDecimal,
    items: z.array(PurchaseOrderItemResponseSchema),
  })
  .strict()
export type PurchaseOrderResponse = z.infer<typeof PurchaseOrderResponseSchema>

export const PurchaseOrderPageSchema = pageSchema(PurchaseOrderResponseSchema)

// 收货单
export const ReceiveOrderItemSchema = z
  .object({
    purchaseOrderCode: z.string(),
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export const ReceiveOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    receiveOrderCode: z.string(),
    supplierCode: z.string(),
    warehouseCode: z.string(),
    status: ReceiveOrderStatusSchema,
    items: z.array(ReceiveOrderItemSchema),
  })
  .strict()
export type ReceiveOrderResponse = z.infer<typeof ReceiveOrderResponseSchema>
export const ReceiveOrderPageSchema = pageSchema(ReceiveOrderResponseSchema)

// 供应商
export const SupplierResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    contactName: z.string(),
    contactPhone: z.string(),
    address: z.string(),
    status: z.number(),
  })
  .strict()
export type SupplierResponse = z.infer<typeof SupplierResponseSchema>
export const SupplierPageSchema = pageSchema(SupplierResponseSchema)
