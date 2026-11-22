import { z } from "zod"
import {
  PurchaseOrderStatusSchema,
  PurchaseReturnStatusSchema,
  ReceiveOrderStatusSchema,
  pageSchema,
} from "./common"

const BigDecimal = z.union([z.number(), z.string()])

// 采购单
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

export type PurchaseOrderItemRequest = {
  skuCode: string
  quantity: number
  unitPrice: number
}

export type CreatePurchaseOrderRequest = {
  purchaseOrderCode: string
  supplierCode: string
  items: PurchaseOrderItemRequest[]
}

export type UpdatePurchaseOrderRequest = {
  supplierCode: string
  items: PurchaseOrderItemRequest[]
}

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

export type ReceiveOrderItemRequest = {
  purchaseOrderCode: string
  skuCode: string
  quantity: number
}

export type CreateReceiveOrderRequest = {
  receiveOrderCode: string
  supplierCode: string
  warehouseCode: string
  items: ReceiveOrderItemRequest[]
}

// 采购退货
export const ReturnItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    unitPrice: BigDecimal,
  })
  .strict()
export type ReturnItemResponse = z.infer<typeof ReturnItemResponseSchema>

export const PurchaseReturnResponseSchema = z
  .object({
    id: z.number().nullable(),
    returnCode: z.string(),
    supplierCode: z.string(),
    purchaseOrderCode: z.string().nullable(),
    status: PurchaseReturnStatusSchema,
    items: z.array(ReturnItemResponseSchema),
  })
  .strict()
export type PurchaseReturnResponse = z.infer<typeof PurchaseReturnResponseSchema>
export const PurchaseReturnPageSchema = pageSchema(PurchaseReturnResponseSchema)

export type ReturnItemRequest = {
  skuCode: string
  quantity: number
  unitPrice: number
}

export type CreatePurchaseReturnRequest = {
  returnCode: string
  supplierCode: string
  purchaseOrderCode?: string | null
  items: ReturnItemRequest[]
}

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

export type CreateSupplierRequest = {
  code: string
  name: string
  contactName?: string
  contactPhone?: string
  address?: string
}

export type UpdateSupplierRequest = {
  name: string
  contactName?: string
  contactPhone?: string
  address?: string
  status?: number
}

// 采购分析
export const SupplierPurchaseAnalysisSchema = z
  .object({
    supplierCode: z.string(),
    supplierName: z.string(),
    purchaseOrderCount: z.number(),
    totalAmount: BigDecimal,
    totalQuantity: z.number(),
  })
  .strict()
export type SupplierPurchaseAnalysis = z.infer<typeof SupplierPurchaseAnalysisSchema>
export const SupplierPurchaseAnalysisListSchema = z.array(SupplierPurchaseAnalysisSchema)

export const SkuPurchaseAnalysisSchema = z
  .object({
    skuCode: z.string(),
    purchaseQuantity: z.number(),
    totalAmount: BigDecimal,
    avgUnitPrice: BigDecimal,
  })
  .strict()
export type SkuPurchaseAnalysis = z.infer<typeof SkuPurchaseAnalysisSchema>
export const SkuPurchaseAnalysisListSchema = z.array(SkuPurchaseAnalysisSchema)

export const PurchaseSummaryAnalysisSchema = z
  .object({
    totalAmount: BigDecimal,
    totalPurchaseOrderCount: z.number(),
    activeSupplierCount: z.number(),
  })
  .strict()
export type PurchaseSummaryAnalysis = z.infer<typeof PurchaseSummaryAnalysisSchema>
