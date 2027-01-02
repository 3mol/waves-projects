import {
  AdapterCapabilityResponseSchema,
  DocumentProjectionStatusSchema,
  ExternalOrderDocumentResponseSchema,
  ExternalProductDocumentResponseSchema,
  FulfillmentWritebackResponseSchema,
  InventoryReportRecordResponseSchema,
  InventoryReportStateResponseSchema,
  InventoryReportStatusSchema,
  MockPlatformStockResponseSchema,
  OrderCancelWritebackResponseSchema,
  PlatformCapabilitySchema,
  ProductPublishRecordResponseSchema,
  PublishMetadataResponseSchema,
  ReplayResultResponseSchema,
  SyncSnapshotSchema,
  SyncStatusMapSchema,
  WritebackStatusSchema,
} from "@/lib/schemas/sync"
import { describe, expect, it } from "vitest"

describe("order-sync 契约校验", () => {
  it("SyncSnapshotSchema 严格解析纳秒级 UTC 时间戳并拒绝多余字段", () => {
    const snapshot = {
      lastTickAt: "2026-11-22T09:17:08.475567985Z",
      pulled: 1,
      published: 1,
      failed: 0,
      elapsedMs: 12,
    }
    expect(SyncSnapshotSchema.parse(snapshot)).toEqual(snapshot)
    expect(SyncSnapshotSchema.safeParse({ ...snapshot, extra: 1 }).success).toBe(false)
  })

  it("SyncStatusMapSchema 允许空对象与部分平台映射，拒绝未知平台或多余字段", () => {
    expect(SyncStatusMapSchema.parse({})).toEqual({})

    const partialMap = {
      INDEPENDENT: {
        lastTickAt: "2026-11-22T09:17:08.475567985Z",
        pulled: 1,
        published: 1,
        failed: 0,
        elapsedMs: 0,
      },
      AMAZON: {
        lastTickAt: "2026-11-22T09:17:08.475613942Z",
        pulled: 0,
        published: 0,
        failed: 0,
        elapsedMs: 0,
      },
    }
    expect(SyncStatusMapSchema.parse(partialMap)).toEqual(partialMap)

    expect(
      SyncStatusMapSchema.safeParse({
        UNKNOWN: partialMap.INDEPENDENT,
      }).success,
    ).toBe(false)

    expect(
      SyncStatusMapSchema.safeParse({
        INDEPENDENT: { ...partialMap.INDEPENDENT, unexpected: true },
      }).success,
    ).toBe(false)
  })

  it("严格校验可售库存上报状态水位、回执台账与 Mock 平台库存契约", () => {
    expect(InventoryReportStatusSchema.options).toEqual([
      "SUCCESS",
      "FAILED",
      "SKIPPED_STALE",
      "SKIPPED_UNSUPPORTED",
    ])

    const state = {
      id: 1,
      shopCode: "SHOP-A",
      platformSku: "PSKU-1",
      salesPlatform: "AMAZON",
      skuCode: "SKU-1",
      lastAppliedVersion: 3,
      lastReportedQty: 55,
      lastStatus: "SUCCESS",
      lastExternalRequestId: "MOCK-REP-1",
      lastError: null,
      lastReportedAt: "2026-12-08T10:00:00",
      updatedAt: "2026-12-08T10:00:00",
      createdAt: "2026-12-08T10:00:00",
    }
    expect(InventoryReportStateResponseSchema.parse(state)).toEqual(state)
    expect(InventoryReportStateResponseSchema.safeParse({ ...state, extra: 1 }).success).toBe(false)

    const record = {
      id: 10,
      reportRequestId: "req-1",
      shopCode: "SHOP-A",
      platformSku: "PSKU-1",
      skuCode: "SKU-1",
      salesPlatform: "AMAZON",
      sellableQty: 55,
      reportVersion: 3,
      forceReport: false,
      status: "SKIPPED_STALE",
      adapterName: "NONE",
      externalRequestId: null,
      responseMessage: "版本过期跳过",
      createdAt: "2026-12-08T10:00:00",
    }
    expect(InventoryReportRecordResponseSchema.parse(record)).toEqual(record)
    expect(InventoryReportRecordResponseSchema.safeParse({ ...record, extra: 1 }).success).toBe(
      false,
    )

    const mockStock = {
      shopCode: "SHOP-A",
      platformSku: "PSKU-1",
      skuCode: "SKU-1",
      salesPlatform: "AMAZON",
      sellableQty: 55,
      reportVersion: 3,
      externalRequestId: "MOCK-REP-1",
      updatedAt: "2026-12-08T10:00:00",
    }
    expect(MockPlatformStockResponseSchema.parse(mockStock)).toEqual(mockStock)
    expect(MockPlatformStockResponseSchema.safeParse({ ...mockStock, extra: 1 }).success).toBe(
      false,
    )
  })

  it("严格校验能力列表、原始文档与重放结果、物流及取消回写台账契约", () => {
    expect(PlatformCapabilitySchema.options).toEqual([
      "PULL_PRODUCTS",
      "PULL_ORDERS",
      "PUSH_TRACKING",
      "PUSH_SELLABLE_STOCK",
      "PUSH_ORDER_CANCEL",
      "PUSH_PRODUCTS",
    ])
    expect(DocumentProjectionStatusSchema.options).toEqual([
      "RAW_SAVED",
      "PUBLISHED",
      "SKIPPED",
      "FAILED",
    ])
    expect(WritebackStatusSchema.options).toEqual([
      "FULFILLMENT_CREATED",
      "SUCCESS",
      "FAILED",
      "SKIPPED_UNSUPPORTED",
    ])

    const cap = {
      adapterName: "MedusaTrackingPusher",
      capability: "PUSH_TRACKING",
      platform: "INDEPENDENT",
      shopCode: "MEDUSA",
      enabled: true,
    }
    expect(AdapterCapabilityResponseSchema.parse(cap)).toEqual(cap)
    expect(AdapterCapabilityResponseSchema.safeParse({ ...cap, extra: 1 }).success).toBe(false)

    const orderDoc = {
      id: 1,
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      adapterName: "MedusaOrderPuller",
      externalOrderId: "order_1",
      statusHint: "pending",
      paymentStatusHint: "captured",
      rawPayload: '{"id":"order_1"}',
      payloadHash: "abc123",
      projectionStatus: "PUBLISHED",
      mapperVersion: 1,
      mappedOrderCode: "MEDUSA-order_1",
      targetEventId: "evt-1",
      replayCount: 0,
      lastReplayedAt: null,
      lastError: null,
      firstFetchedAt: "2026-12-26T10:00:00",
      lastFetchedAt: "2026-12-26T10:00:00",
      createdAt: "2026-12-26T10:00:00",
      updatedAt: "2026-12-26T10:00:00",
    }
    expect(ExternalOrderDocumentResponseSchema.parse(orderDoc)).toEqual(orderDoc)
    expect(ExternalOrderDocumentResponseSchema.safeParse({ ...orderDoc, extra: 1 }).success).toBe(
      false,
    )

    const productDoc = {
      id: 2,
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      adapterName: "MedusaProductPuller",
      externalProductId: "prod_1",
      statusHint: "published",
      rawPayload: '{"id":"prod_1"}',
      payloadHash: "def456",
      projectionStatus: "PUBLISHED",
      mapperVersion: 1,
      mappedSkuCount: 3,
      replayCount: 1,
      lastReplayedAt: "2026-12-26T11:00:00",
      lastError: null,
      firstFetchedAt: "2026-12-26T10:00:00",
      lastFetchedAt: "2026-12-26T10:30:00",
      createdAt: "2026-12-26T10:00:00",
      updatedAt: "2026-12-26T10:30:00",
    }
    expect(ExternalProductDocumentResponseSchema.parse(productDoc)).toEqual(productDoc)
    expect(
      ExternalProductDocumentResponseSchema.safeParse({ ...productDoc, extra: 1 }).success,
    ).toBe(false)

    const replayResult = { matched: 3, published: 2, skipped: 1, failed: 0 }
    expect(ReplayResultResponseSchema.parse(replayResult)).toEqual(replayResult)
    expect(ReplayResultResponseSchema.safeParse({ ...replayResult, extra: 1 }).success).toBe(false)

    const fulfillmentWb = {
      id: 3,
      packageCode: "PKG-1",
      salesOrderCode: "MEDUSA-order_1",
      platformOrderNo: "order_1",
      fulfillmentOrderCode: "FO-1",
      shipmentCode: "SHP-1",
      channelCode: "DHL",
      trackingNo: "TRK-1",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      status: "SUCCESS",
      adapterName: "MedusaTrackingPusher",
      externalFulfillmentId: "ful_1",
      externalShipmentId: "ful_1",
      retryCount: 0,
      lastError: null,
      lastAttemptedAt: "2026-12-26T12:00:00",
      createdAt: "2026-12-26T12:00:00",
      updatedAt: "2026-12-26T12:00:00",
    }
    expect(FulfillmentWritebackResponseSchema.parse(fulfillmentWb)).toEqual(fulfillmentWb)
    expect(
      FulfillmentWritebackResponseSchema.safeParse({ ...fulfillmentWb, extra: 1 }).success,
    ).toBe(false)

    const cancelWb = {
      id: 4,
      salesOrderCode: "MEDUSA-order_2",
      platformOrderNo: "order_2",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      reason: "buyer cancelled",
      status: "FAILED",
      adapterName: "MedusaOrderCancelPusher",
      retryCount: 1,
      lastError: "already shipped",
      lastAttemptedAt: "2026-12-26T12:05:00",
      createdAt: "2026-12-26T12:00:00",
      updatedAt: "2026-12-26T12:05:00",
    }
    expect(OrderCancelWritebackResponseSchema.parse(cancelWb)).toEqual(cancelWb)
    expect(OrderCancelWritebackResponseSchema.safeParse({ ...cancelWb, extra: 1 }).success).toBe(
      false,
    )

    const meta = {
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      adapterName: "MedusaProductPusher",
      adapterEnabled: true,
      reachable: true,
      errorMessage: null,
      salesChannels: [{ id: "sc_1", name: "Default", disabled: false }],
      shippingProfiles: [{ id: "sp_1", name: "Standard", type: "default" }],
      regions: [{ id: "reg_1", name: "EU", currencyCode: "eur", countries: ["DE"] }],
      supportedCurrencies: ["eur", "usd"],
      stockLocations: [{ id: "sloc_1", name: "Main" }],
      categories: [
        { id: "pcat_1", name: "Tees", handle: "tees", active: true, parentCategoryId: null },
      ],
      fetchedAt: "2026-12-26T12:00:00Z",
    }
    expect(PublishMetadataResponseSchema.parse(meta)).toEqual(meta)
    expect(PublishMetadataResponseSchema.safeParse({ ...meta, extra: 1 }).success).toBe(false)

    const pubRecord = {
      id: 7,
      publishRequestId: "PUB-1",
      listingId: 1,
      spuCode: "SPU-1",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      action: "CREATE_OR_UPDATE",
      status: "FAILED",
      adapterName: "MedusaProductPusher",
      externalProductId: null,
      errorCode: "SKU_CONFLICT",
      lastError: "SKU 已存在",
      stepLogs: [
        {
          step: "create_product",
          label: "创建商品",
          status: "FAILED",
          durationMs: 88,
          httpStatus: 400,
          detail: "SKU 冲突",
          rawError: '{"message":"already exists"}',
        },
      ],
      retryCount: 0,
      lastAttemptedAt: "2026-12-26T12:10:00",
      createdAt: "2026-12-26T12:10:00",
      updatedAt: "2026-12-26T12:10:00",
    }
    expect(ProductPublishRecordResponseSchema.parse(pubRecord)).toEqual(pubRecord)
    expect(ProductPublishRecordResponseSchema.safeParse({ ...pubRecord, extra: 1 }).success).toBe(
      false,
    )
  })
})
