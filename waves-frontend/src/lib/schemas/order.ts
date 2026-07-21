import { z } from "zod"
import {
  FulfillmentStatusSchema,
  PackageStatusSchema,
  SalesOrderStatusSchema,
  SalesPlatformSchema,
  pageSchema,
} from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const SalesOrderItemResponseSchema = z.object({
  platformSku: z.string(),
  productSku: z.string(),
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
export const SalesOrderPageSchema = pageSchema(SalesOrderResponseSchema)

// 履约单
export const FulfillmentItemSchema = z.object({
  skuCode: z.string(),
  quantity: z.number(),
})
export const PackageResponseInlineSchema = z.object({
  id: z.number().nullable(),
  packageCode: z.string(),
  fulfillmentOrderCode: z.string(),
  weight: BigDecimal.nullable(),
  shipmentCode: z.string().nullable(),
  status: PackageStatusSchema,
  items: z.array(
    z.object({
      skuCode: z.string(),
      quantity: z.number(),
    }),
  ),
})
export const FulfillmentOrderResponseSchema = z.object({
  id: z.number().nullable(),
  fulfillmentOrderCode: z.string(),
  salesOrderCode: z.string(),
  warehouseCode: z.string(),
  outboundOrderCode: z.string().nullable(),
  status: FulfillmentStatusSchema,
  items: z.array(FulfillmentItemSchema),
  packages: z.array(PackageResponseInlineSchema),
})
export type FulfillmentOrderResponse = z.infer<typeof FulfillmentOrderResponseSchema>
export const FulfillmentOrderListSchema = z.array(FulfillmentOrderResponseSchema)
export const FulfillmentOrderPageSchema = pageSchema(FulfillmentOrderResponseSchema)

// 包裹
export const PackageResponseSchema = z.object({
  id: z.number().nullable(),
  packageCode: z.string(),
  fulfillmentOrderCode: z.string(),
  weight: BigDecimal.nullable(),
  shipmentCode: z.string().nullable(),
  status: PackageStatusSchema,
  items: z.array(
    z.object({
      skuCode: z.string(),
      quantity: z.number(),
    }),
  ),
})
export type PackageResponse = z.infer<typeof PackageResponseSchema>
export const PackageListSchema = z.array(PackageResponseSchema)
export const PackagePageSchema = pageSchema(PackageResponseSchema)
