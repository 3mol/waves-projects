import { z } from "zod"
import { BoxStatusSchema, TransferStatusSchema, pageSchema } from "./common"

export const TransferItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    dispatchedQuantity: z.number(),
    deliveredQuantity: z.number(),
  })
  .strict()
export type TransferItem = z.infer<typeof TransferItemResponseSchema>

export const BoxItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export type BoxItem = z.infer<typeof BoxItemResponseSchema>

export const BoxResponseSchema = z
  .object({
    id: z.number().nullable(),
    boxCode: z.string(),
    transferOrderCode: z.string(),
    status: BoxStatusSchema,
    shipmentCode: z.string().nullable(),
    items: z.array(BoxItemResponseSchema),
    dispatchedAt: z.string().nullable(),
    deliveredAt: z.string().nullable(),
  })
  .strict()
export type Box = z.infer<typeof BoxResponseSchema>

export const TransferOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    transferOrderCode: z.string(),
    fromWarehouseCode: z.string(),
    toWarehouseCode: z.string(),
    status: TransferStatusSchema,
    outboundOrderCode: z.string().nullable(),
    remark: z.string().nullable(),
    items: z.array(TransferItemResponseSchema),
    boxes: z.array(BoxResponseSchema),
    confirmedAt: z.string().nullable(),
    completedAt: z.string().nullable(),
    cancelledAt: z.string().nullable(),
  })
  .strict()
export type TransferOrderResponse = z.infer<typeof TransferOrderResponseSchema>

export const TransferOrderListSchema = z.array(TransferOrderResponseSchema)
export const TransferOrderPageSchema = pageSchema(TransferOrderResponseSchema)
