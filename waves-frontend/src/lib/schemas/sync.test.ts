import { SyncSnapshotSchema, SyncStatusMapSchema } from "@/lib/schemas/sync"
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
})
