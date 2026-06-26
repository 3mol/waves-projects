import { z } from "zod"
import { SalesOrderStatusSchema, SalesPlatformSchema } from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const SalesOrderItemResponseSchema = z.object({
  skuCode: z.string(),
  goodsId: z.number().nullable(),
  quantity: z.number(),
  unitPrice: BigDecimal,
})
export type SalesOrderItem = z.infer<typeof SalesOrderItemResponseSchema>

export const SalesOrderResponseSchema = z.object({
  id: z.number().nullable(),
  salesOrderCode: z.string(),
  platformOrderNo: z.string(),
  salesPlatform: SalesPlatformSchema,
  status: SalesOrderStatusSchema,
  totalAmount: BigDecimal,
  items: z.array(SalesOrderItemResponseSchema),
})
export type SalesOrderResponse = z.infer<typeof SalesOrderResponseSchema>

export const SalesOrderListSchema = z.array(SalesOrderResponseSchema)
