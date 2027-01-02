import { z } from "zod"
import { SalesPlatformSchema, pageSchema } from "./common"
import { PublishActionSchema, PublishStepLogSchema } from "./spu-publish"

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
    createdAt: z.string().nullable(),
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

// ---- 外部渠道集成中枢：能力 / 原始文档与重放 / 回写台账（阶段 3 第 5 站） ----

export const PlatformCapabilitySchema = z.enum([
  "PULL_PRODUCTS",
  "PULL_ORDERS",
  "PUSH_TRACKING",
  "PUSH_SELLABLE_STOCK",
  "PUSH_ORDER_CANCEL",
  "PUSH_PRODUCTS",
])
export type PlatformCapability = z.infer<typeof PlatformCapabilitySchema>
export const PlatformCapabilityLabels: Record<PlatformCapability, string> = {
  PULL_PRODUCTS: "拉取商品",
  PULL_ORDERS: "拉取订单",
  PUSH_TRACKING: "回写运单号",
  PUSH_SELLABLE_STOCK: "上报可售库存",
  PUSH_ORDER_CANCEL: "同步取消订单",
  PUSH_PRODUCTS: "商品刊登",
}

export const AdapterCapabilityResponseSchema = z
  .object({
    adapterName: z.string(),
    capability: PlatformCapabilitySchema,
    platform: SalesPlatformSchema,
    shopCode: z.string().nullable(),
    enabled: z.boolean(),
  })
  .strict()
export type AdapterCapabilityResponse = z.infer<typeof AdapterCapabilityResponseSchema>

export const DocumentProjectionStatusSchema = z.enum([
  "RAW_SAVED",
  "PUBLISHED",
  "SKIPPED",
  "FAILED",
])
export type DocumentProjectionStatus = z.infer<typeof DocumentProjectionStatusSchema>
export const DocumentProjectionStatusLabels: Record<DocumentProjectionStatus, string> = {
  RAW_SAVED: "仅留存",
  PUBLISHED: "已投影发布",
  SKIPPED: "已跳过",
  FAILED: "映射失败",
}

export const ExternalOrderDocumentResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    adapterName: z.string(),
    externalOrderId: z.string(),
    statusHint: z.string().nullable(),
    paymentStatusHint: z.string().nullable(),
    rawPayload: z.string(),
    payloadHash: z.string(),
    projectionStatus: DocumentProjectionStatusSchema,
    mapperVersion: z.number(),
    mappedOrderCode: z.string().nullable(),
    targetEventId: z.string().nullable(),
    replayCount: z.number(),
    lastReplayedAt: z.string().nullable(),
    lastError: z.string().nullable(),
    firstFetchedAt: z.string(),
    lastFetchedAt: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ExternalOrderDocumentResponse = z.infer<typeof ExternalOrderDocumentResponseSchema>
export const ExternalOrderDocumentPageSchema = pageSchema(ExternalOrderDocumentResponseSchema)

export const ExternalProductDocumentResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    adapterName: z.string(),
    externalProductId: z.string(),
    statusHint: z.string().nullable(),
    rawPayload: z.string(),
    payloadHash: z.string(),
    projectionStatus: DocumentProjectionStatusSchema,
    mapperVersion: z.number(),
    mappedSkuCount: z.number(),
    replayCount: z.number(),
    lastReplayedAt: z.string().nullable(),
    lastError: z.string().nullable(),
    firstFetchedAt: z.string(),
    lastFetchedAt: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ExternalProductDocumentResponse = z.infer<typeof ExternalProductDocumentResponseSchema>
export const ExternalProductDocumentPageSchema = pageSchema(ExternalProductDocumentResponseSchema)

export const ReplayResultResponseSchema = z
  .object({
    matched: z.number(),
    published: z.number(),
    skipped: z.number(),
    failed: z.number(),
  })
  .strict()
export type ReplayResultResponse = z.infer<typeof ReplayResultResponseSchema>

export const WritebackStatusSchema = z.enum([
  "FULFILLMENT_CREATED",
  "SUCCESS",
  "FAILED",
  "SKIPPED_UNSUPPORTED",
])
export type WritebackStatus = z.infer<typeof WritebackStatusSchema>
export const WritebackStatusLabels: Record<WritebackStatus, string> = {
  FULFILLMENT_CREATED: "待回写运单",
  SUCCESS: "回写成功",
  FAILED: "回写失败",
  SKIPPED_UNSUPPORTED: "未启用适配器",
}

export const FulfillmentWritebackResponseSchema = z
  .object({
    id: z.number().nullable(),
    packageCode: z.string(),
    salesOrderCode: z.string(),
    platformOrderNo: z.string(),
    fulfillmentOrderCode: z.string(),
    shipmentCode: z.string(),
    channelCode: z.string(),
    trackingNo: z.string(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    status: WritebackStatusSchema,
    adapterName: z.string(),
    externalFulfillmentId: z.string().nullable(),
    externalShipmentId: z.string().nullable(),
    retryCount: z.number(),
    lastError: z.string().nullable(),
    lastAttemptedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type FulfillmentWritebackResponse = z.infer<typeof FulfillmentWritebackResponseSchema>
export const FulfillmentWritebackPageSchema = pageSchema(FulfillmentWritebackResponseSchema)

export const OrderCancelWritebackResponseSchema = z
  .object({
    id: z.number().nullable(),
    salesOrderCode: z.string(),
    platformOrderNo: z.string(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    reason: z.string().nullable(),
    status: WritebackStatusSchema,
    adapterName: z.string(),
    retryCount: z.number(),
    lastError: z.string().nullable(),
    lastAttemptedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type OrderCancelWritebackResponse = z.infer<typeof OrderCancelWritebackResponseSchema>
export const OrderCancelWritebackPageSchema = pageSchema(OrderCancelWritebackResponseSchema)

// ---- 商品刊登元数据探测与回写台账（阶段 3 第 6 站） ----

export const ChannelSalesChannelOptionSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    disabled: z.boolean(),
  })
  .strict()
export type ChannelSalesChannelOption = z.infer<typeof ChannelSalesChannelOptionSchema>

export const ChannelShippingProfileOptionSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    type: z.string().nullable(),
  })
  .strict()
export type ChannelShippingProfileOption = z.infer<typeof ChannelShippingProfileOptionSchema>

export const ChannelRegionOptionSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    currencyCode: z.string(),
    countries: z.array(z.string()),
  })
  .strict()
export type ChannelRegionOption = z.infer<typeof ChannelRegionOptionSchema>

export const ChannelStockLocationOptionSchema = z
  .object({
    id: z.string(),
    name: z.string(),
  })
  .strict()
export type ChannelStockLocationOption = z.infer<typeof ChannelStockLocationOptionSchema>

export const ChannelCategoryOptionSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    handle: z.string().nullable(),
    active: z.boolean(),
    parentCategoryId: z.string().nullable(),
  })
  .strict()
export type ChannelCategoryOption = z.infer<typeof ChannelCategoryOptionSchema>

export const PublishMetadataResponseSchema = z
  .object({
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema.nullable(),
    adapterName: z.string(),
    adapterEnabled: z.boolean(),
    reachable: z.boolean(),
    errorMessage: z.string().nullable(),
    salesChannels: z.array(ChannelSalesChannelOptionSchema),
    shippingProfiles: z.array(ChannelShippingProfileOptionSchema),
    regions: z.array(ChannelRegionOptionSchema),
    supportedCurrencies: z.array(z.string()),
    stockLocations: z.array(ChannelStockLocationOptionSchema),
    categories: z.array(ChannelCategoryOptionSchema),
    fetchedAt: z.string(),
  })
  .strict()
export type PublishMetadataResponse = z.infer<typeof PublishMetadataResponseSchema>

export const ProductPublishRecordStatusSchema = z.enum(["SUCCESS", "FAILED", "SKIPPED_UNSUPPORTED"])
export type ProductPublishRecordStatus = z.infer<typeof ProductPublishRecordStatusSchema>
export const ProductPublishRecordStatusLabels: Record<ProductPublishRecordStatus, string> = {
  SUCCESS: "刊登成功",
  FAILED: "刊登失败",
  SKIPPED_UNSUPPORTED: "未启用适配器",
}

export const ProductPublishRecordResponseSchema = z
  .object({
    id: z.number().nullable(),
    publishRequestId: z.string(),
    listingId: z.number(),
    spuCode: z.string(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    action: PublishActionSchema,
    status: ProductPublishRecordStatusSchema,
    adapterName: z.string(),
    externalProductId: z.string().nullable(),
    errorCode: z.string().nullable(),
    lastError: z.string().nullable(),
    stepLogs: z.array(PublishStepLogSchema),
    retryCount: z.number(),
    lastAttemptedAt: z.string().nullable(),
    createdAt: z.string().nullable(),
    updatedAt: z.string().nullable(),
  })
  .strict()
export type ProductPublishRecordResponse = z.infer<typeof ProductPublishRecordResponseSchema>
export const ProductPublishRecordPageSchema = pageSchema(ProductPublishRecordResponseSchema)
