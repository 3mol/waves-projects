import { z } from "zod"
import { PurchaseOrderStatusSchema } from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const PurchaseOrderItemResponseSchema = z.object({
  skuCode: z.string(),
  quantity: z.number(),
  unitPrice: BigDecimal,
  receivedQuantity: z.number(),
})
export type PurchaseOrderItem = z.infer<typeof PurchaseOrderItemResponseSchema>

export const PurchaseOrderResponseSchema = z.object({
  id: z.number().nullable(),
  purchaseOrderCode: z.string(),
  supplierCode: z.string(),
  status: PurchaseOrderStatusSchema,
  totalAmount: BigDecimal,
  items: z.array(PurchaseOrderItemResponseSchema),
})
export type PurchaseOrderResponse = z.infer<typeof PurchaseOrderResponseSchema>

export const PurchaseOrderListSchema = z.array(PurchaseOrderResponseSchema)
