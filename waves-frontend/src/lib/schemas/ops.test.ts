import {
  DLT_OPS_SERVICES,
  DeadLetterRecordSchema,
  DltReplayBatchResultSchema,
  OUTBOX_OPS_SERVICES,
  OutboxRecordSchema,
  extractTraceIdFromTraceparent,
  formatPayloadJson,
  shortExceptionClass,
} from "@/lib/schemas/ops"
import { describe, expect, it } from "vitest"

describe("ops schemas and helpers", () => {
  it("parses DeadLetterRecord, DltReplayBatchResult, and OutboxRecord strictly", () => {
    const validDlt = {
      id: 42,
      originalTopic: "PlatformOrderReceived",
      originalPartition: 0,
      originalOffset: 108,
      dltTopic: "PlatformOrderReceived-dlt",
      consumerGroup: "waves-order",
      eventId: null,
      eventKey: "PORD-108",
      eventType: "cc.miaooo.waves.common.event.PlatformOrderReceived",
      payloadJson: "{poison-raw-bytes",
      traceparent: "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
      exceptionClass: "cc.miaooo.waves.common.exception.BusinessException",
      exceptionMessage: "SKU not found",
      stacktrace: "stack...",
      status: "OPEN",
      replayCount: 0,
      replayedAt: null,
      resolutionNote: null,
      createdAt: "2026-11-28T03:00:00Z",
      updatedAt: "2026-11-28T03:00:00Z",
    }
    expect(DeadLetterRecordSchema.safeParse(validDlt).success).toBe(true)
    expect(DeadLetterRecordSchema.safeParse({ ...validDlt, unexpectedField: 1 }).success).toBe(
      false,
    )

    const validBatch = {
      requested: 2,
      succeeded: 1,
      failed: 1,
      failures: [{ id: 2, reason: "死信记录已忽略，不可重放: 2" }],
    }
    expect(DltReplayBatchResultSchema.safeParse(validBatch).success).toBe(true)
    expect(DltReplayBatchResultSchema.safeParse({ ...validBatch, extra: true }).success).toBe(false)

    const validOutbox = {
      id: 7,
      eventId: "evt-7",
      topic: "SalesOrderReceivableRequested",
      eventKey: "SO-7",
      eventType: "cc.miaooo.waves.common.event.SalesOrderReceivableRequested",
      payloadJson: '{"amount":100}',
      traceparent: null,
      status: "DEAD",
      retryCount: 10,
      nextRetryAt: "2026-11-28T03:10:00Z",
      lastError: "Kafka timeout",
      createdAt: "2026-11-28T03:00:00Z",
      sentAt: null,
    }
    expect(OutboxRecordSchema.safeParse(validOutbox).success).toBe(true)
    expect(OutboxRecordSchema.safeParse({ ...validOutbox, extraField: "x" }).success).toBe(false)
  })

  it("extracts W3C traceId, formats JSON safely, and shortens exception class names", () => {
    expect(
      extractTraceIdFromTraceparent("00-4BF92F3577B34DA6A3CE929D0E0E4736-00F067AA0BA902B7-01"),
    ).toBe("4bf92f3577b34da6a3ce929d0e0e4736")
    expect(extractTraceIdFromTraceparent("invalid")).toBeNull()
    expect(extractTraceIdFromTraceparent(null)).toBeNull()

    const pretty = formatPayloadJson('{"b":2,"a":1}')
    expect(pretty.isJson).toBe(true)
    expect(pretty.formatted).toContain('\n  "b": 2')

    const poison = formatPayloadJson("{not-json")
    expect(poison.isJson).toBe(false)
    expect(poison.formatted).toBe("{not-json")

    expect(shortExceptionClass("cc.miaooo.waves.common.exception.BusinessException")).toBe(
      "BusinessException",
    )
    expect(shortExceptionClass(null)).toBe("—")
  })

  it("includes waves-base (Outbox only), waves-goods, waves-inventory and waves-order-sync in ops service registries", () => {
    const outboxMap = Object.fromEntries(OUTBOX_OPS_SERVICES.map((s) => [s.code, s.topics]))
    expect(outboxMap["waves-base"]).toEqual(["ShopSecretConfigChanged"])
    expect(outboxMap["waves-goods"]).toEqual(["GoodsListingChanged", "GoodsPublishRequested"])
    expect(outboxMap["waves-inventory"]).toContain("InventoryAvailableChanged")
    expect(outboxMap["waves-inventory"]).toContain("SellableInventoryReportRequested")
    expect(outboxMap["waves-order"]).toContain("SalesPackageHandedOver")
    expect(outboxMap["waves-order"]).toContain("SalesOrderCancelled")
    expect(outboxMap["waves-order"]).toContain("SalesOrderSkuMissing")
    expect(outboxMap["waves-order-sync"]).toContain("PlatformOrderReceived")
    expect(outboxMap["waves-order-sync"]).toContain("PlatformProductSynced")
    expect(outboxMap["waves-order-sync"]).toContain("GoodsPublishCompleted")

    const dltMap = Object.fromEntries(DLT_OPS_SERVICES.map((s) => [s.code, s.topics]))
    expect(dltMap["waves-base"]).toBeUndefined()
    expect(dltMap["waves-inventory"]).toEqual([
      "ShipmentCompleted",
      "InventoryAvailableChanged",
      "GoodsListingChanged",
      "TransferCompleted",
      "PurchaseCostAdjusted",
    ])
    expect(dltMap["waves-settlement"]).toContain("SettlementAdjustmentRequested")
    expect(dltMap["waves-goods"]).toEqual(["PlatformProductSynced", "GoodsPublishCompleted"])
    expect(dltMap["waves-order"]).toContain("GoodsListingChanged")
    expect(dltMap["waves-order-sync"]).toEqual([
      "SellableInventoryReportRequested",
      "SalesPackageHandedOver",
      "SalesOrderCancelled",
      "GoodsListingChanged",
      "SalesOrderSkuMissing",
      "GoodsPublishRequested",
      "ShopSecretConfigChanged",
    ])
    expect(dltMap["waves-stats"]).toHaveLength(9)
    expect(dltMap["waves-stats"]).not.toContain("PurchaseCostAdjusted")
  })
})
