import { z } from "zod"
import { SalesPlatformSchema, pageSchema } from "./common"

export type SalesPlatform = z.infer<typeof SalesPlatformSchema>

export const SYNC_PLATFORMS = SalesPlatformSchema.options

export const SyncSnapshotSchema = z
  .object({
    lastTickAt: z.string(),
    pulled: z.number(),
    published: z.number(),
    failed: z.number(),
    elapsedMs: z.number(),
  })
  .strict()
export type SyncSnapshot = z.infer<typeof SyncSnapshotSchema>

export const SyncStatusMapSchema = z
  .object({
    AMAZON: SyncSnapshotSchema,
    SHOPIFY: SyncSnapshotSchema,
    EBAY: SyncSnapshotSchema,
    WALMART: SyncSnapshotSchema,
    INDEPENDENT: SyncSnapshotSchema,
  })
  .partial()
  .strict()
export type SyncStatusMap = z.infer<typeof SyncStatusMapSchema>

// ---- 可售库存上报状态与流水台账（阶段 3 第 2 站 4-5/5） ----

export const InventoryReportStatusSchema = z.enum([
  "SUCCESS",
  "FAILED",
  "SKIPPED_STALE",
  "SKIPPED_UNSUPPORTED",
])
export type InventoryReportStatus = z.infer<typeof InventoryReportStatusSchema>
export const InventoryReportStatusLabels: Record<InventoryReportStatus, string> = {
  SUCCESS: "上报成功",
  FAILED: "上报失败",
  SKIPPED_STALE: "过期跳过",
  SKIPPED_UNSUPPORTED: "未启用适配器",
}

export const InventoryReportStateResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    platformSku: z.string(),
    salesPlatform: SalesPlatformSchema,
    skuCode: z.string(),
    lastAppliedVersion: z.number(),
    lastReportedQty: z.number().nullable(),
    lastStatus: InventoryReportStatusSchema,
    lastExternalRequestId: z.string().nullable(),
    lastError: z.string().nullable(),
    lastReportedAt: z.string().nullable(),
    updatedAt: z.string().nullable(),
  })
  .strict()
export type InventoryReportStateResponse = z.infer<typeof InventoryReportStateResponseSchema>
export const InventoryReportStatePageSchema = pageSchema(InventoryReportStateResponseSchema)

export const InventoryReportRecordResponseSchema = z
  .object({
    id: z.number().nullable(),
    reportRequestId: z.string(),
    shopCode: z.string(),
    platformSku: z.string(),
    skuCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    sellableQty: z.number(),
    reportVersion: z.number(),
    forceReport: z.boolean(),
    status: InventoryReportStatusSchema,
    adapterName: z.string(),
    externalRequestId: z.string().nullable(),
    responseMessage: z.string().nullable(),
    createdAt: z.string().nullable(),
  })
  .strict()
export type InventoryReportRecordResponse = z.infer<typeof InventoryReportRecordResponseSchema>
export const InventoryReportRecordPageSchema = pageSchema(InventoryReportRecordResponseSchema)

export const MockPlatformStockResponseSchema = z
  .object({
    shopCode: z.string(),
    platformSku: z.string(),
    skuCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    sellableQty: z.number(),
    reportVersion: z.number(),
    externalRequestId: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type MockPlatformStockResponse = z.infer<typeof MockPlatformStockResponseSchema>
