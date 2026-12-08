import {
  InventoryReportRecordResponseSchema,
  InventoryReportStateResponseSchema,
  InventoryReportStatusSchema,
  MockPlatformStockResponseSchema,
  SyncSnapshotSchema,
  SyncStatusMapSchema,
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
})
