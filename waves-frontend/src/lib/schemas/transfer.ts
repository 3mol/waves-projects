import { z } from "zod"
import { BoxStatusSchema, TransferStatusSchema, pageSchema } from "./common"

// ---- 调拨单（TransferOrder，DDD 重构后契约，对齐后端 TransferOrderDto.kt）----

export const TransferItemResponseSchema = z
  .object({
    skuCode: z.string(),
    quantity: z.number(),
    dispatchedQuantity: z.number(),
    deliveredQuantity: z.number(),
    cancelledQuantity: z.number(),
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
    inboundOrderCode: z.string().nullable(),
    items: z.array(BoxItemResponseSchema),
    weight: z.number().nullable(),
    dispatchedAt: z.string().nullable(),
    deliveredAt: z.string().nullable(),
  })
  .strict()
export type Box = z.infer<typeof BoxResponseSchema>

export const TransferOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    transferOrderCode: z.string(),
    transferPlanCode: z.string().nullable(),
    fromWarehouseCode: z.string(),
    toWarehouseCode: z.string(),
    status: TransferStatusSchema,
    fulfillmentCode: z.string().nullable(),
    outboundOrderCode: z.string().nullable(),
    remark: z.string().nullable(),
    labels: z.array(z.string()),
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

/** 数量流水（审计/回溯）：kind 的中文映射见 common.ts TransferFlowKindLabels。 */
export const TransferFlowResponseSchema = z
  .object({
    skuCode: z.string(),
    kind: z.string(),
    qty: z.number(),
    sourceRef: z.string(),
    operatorId: z.string(),
    createdAt: z.string(),
  })
  .strict()
export type TransferFlowResponse = z.infer<typeof TransferFlowResponseSchema>

// 手写请求类型（本仓库约定：请求体不用 zod，表单走原生校验）

export type CreateTransferOrderRequest = {
  transferOrderCode: string
  transferPlanCode?: string
  fromWarehouseCode: string
  toWarehouseCode: string
  items: { skuCode: string; quantity: number }[]
  remark?: string
}

export type CancelItemsRequest = {
  items: { skuCode: string; quantity: number }[]
  reason?: string
}

// ---- 调拨计划（TransferPlan，对齐后端 TransferPlanDto.kt）----

export const QuotaLineResponseSchema = z
  .object({
    toWarehouseCode: z.string(),
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export type QuotaLineResponse = z.infer<typeof QuotaLineResponseSchema>

export const QuotaBatchResponseSchema = z
  .object({
    batchCode: z.string(),
    importTaskCode: z.string(),
    lines: z.array(QuotaLineResponseSchema),
  })
  .strict()
export type QuotaBatchResponse = z.infer<typeof QuotaBatchResponseSchema>

export const TransferPlanResponseSchema = z
  .object({
    transferPlanCode: z.string(),
    status: z.string(),
    remark: z.string().nullable(),
    batches: z.array(QuotaBatchResponseSchema),
  })
  .strict()
export type TransferPlanResponse = z.infer<typeof TransferPlanResponseSchema>

export const TransferPlanPageSchema = pageSchema(TransferPlanResponseSchema)

/** 余量（实时计算：Σ批次行 − Σ活跃占用，按 目的仓×SKU）。 */
export const QuotaRemainingResponseSchema = z
  .object({
    toWarehouseCode: z.string(),
    skuCode: z.string(),
    remaining: z.number(),
  })
  .strict()
export type QuotaRemainingResponse = z.infer<typeof QuotaRemainingResponseSchema>

export type CreateTransferPlanRequest = {
  transferPlanCode: string
  remark?: string
}

/** 单批导入请求（单聚合原子）：importTaskCode 为幂等键。 */
export type ImportQuotaBatchRequest = {
  importTaskCode: string
  lines: { toWarehouseCode: string; skuCode: string; quantity: number }[]
}
