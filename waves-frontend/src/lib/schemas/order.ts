import { z } from "zod"
import {
  FulfillmentStatusSchema,
  PackageStatusSchema,
  SalesOrderStatusSchema,
  SalesPlatformSchema,
  pageSchema,
} from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const SalesOrderItemResponseSchema = z
  .object({
    platformSku: z.string(),
    productSku: z.string(),
    quantity: z.number(),
    unitPrice: BigDecimal,
  })
  .strict()
export type SalesOrderItem = z.infer<typeof SalesOrderItemResponseSchema>

export const SalesOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    salesOrderCode: z.string(),
    platformOrderNo: z.string(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    status: SalesOrderStatusSchema,
    abnormalReason: z.string().nullable().optional(),
    abnormalDetail: z.string().nullable().optional(),
    totalAmount: BigDecimal,
    items: z.array(SalesOrderItemResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SalesOrderResponse = z.infer<typeof SalesOrderResponseSchema>

export const SalesOrderPageSchema = pageSchema(SalesOrderResponseSchema)

export interface SalesOrderItemRequest {
  platformSku: string
  quantity: number
  unitPrice: number
}

export interface CreateSalesOrderRequest {
  salesOrderCode: string
  platformOrderNo?: string
  shopCode: string
  salesPlatform: z.infer<typeof SalesPlatformSchema>
  items: SalesOrderItemRequest[]
}

// 履约单
export const FulfillmentItemSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export const PackageResponseInlineSchema = z
  .object({
    id: z.number().nullable(),
    packageCode: z.string(),
    fulfillmentOrderCode: z.string(),
    weight: BigDecimal.nullable(),
    shipmentCode: z.string().nullable(),
    status: PackageStatusSchema,
    items: z.array(
      z
        .object({
          skuCode: z.string(),
          quantity: z.number(),
        })
        .strict(),
    ),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export const FulfillmentOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    fulfillmentOrderCode: z.string(),
    salesOrderCode: z.string(),
    warehouseCode: z.string(),
    outboundOrderCode: z.string().nullable(),
    status: FulfillmentStatusSchema,
    items: z.array(FulfillmentItemSchema),
    packages: z.array(PackageResponseInlineSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type FulfillmentOrderResponse = z.infer<typeof FulfillmentOrderResponseSchema>
export const FulfillmentOrderPageSchema = pageSchema(FulfillmentOrderResponseSchema)
export const FulfillmentOrderListSchema = z.array(FulfillmentOrderResponseSchema)

// 包裹
export const PackageResponseSchema = z
  .object({
    id: z.number().nullable(),
    packageCode: z.string(),
    fulfillmentOrderCode: z.string(),
    weight: BigDecimal.nullable(),
    shipmentCode: z.string().nullable(),
    status: PackageStatusSchema,
    items: z.array(
      z
        .object({
          skuCode: z.string(),
          quantity: z.number(),
        })
        .strict(),
    ),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type PackageResponse = z.infer<typeof PackageResponseSchema>
export const PackagePageSchema = pageSchema(PackageResponseSchema)
export const PackageListSchema = z.array(PackageResponseSchema)
