import {
  DeadLetterRecordSchema,
  DltReplayBatchResultSchema,
  OpsEventsCatalogSchema,
  OpsServiceEntrySchema,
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

  it("parses OpsServiceEntry and OpsEventsCatalog strictly", () => {
    const validEntry = {
      code: "waves-trade",
      label: "交易服务",
      topics: ["PlatformOrderReceived", "GoodsListingChanged"],
    }
    expect(OpsServiceEntrySchema.safeParse(validEntry).success).toBe(true)
    expect(OpsServiceEntrySchema.safeParse({ ...validEntry, extra: 1 }).success).toBe(false)

    const validCatalog = {
      dltServices: [validEntry],
      outboxServices: [
        {
          code: "waves-base",
          label: "基础数据服务",
          topics: ["ShopSecretConfigChanged"],
        },
      ],
    }
    expect(OpsEventsCatalogSchema.safeParse(validCatalog).success).toBe(true)
    expect(OpsEventsCatalogSchema.safeParse({ dltServices: [], outboxServices: [] }).success).toBe(
      true,
    )
    expect(OpsEventsCatalogSchema.safeParse({ ...validCatalog, unexpected: true }).success).toBe(
      false,
    )
  })
})
