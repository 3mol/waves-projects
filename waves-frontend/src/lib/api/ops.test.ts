import { getOpsEventsCatalog } from "@/lib/api/ops"
import { afterEach, describe, expect, it, vi } from "vitest"

describe("ops api", () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it("getOpsEventsCatalog fetches /api/ops/events/catalog and parses strictly", async () => {
    const payload = {
      code: 200,
      message: "success",
      data: {
        dltServices: [
          {
            code: "waves-trade",
            label: "交易服务",
            topics: ["PlatformOrderReceived"],
          },
        ],
        outboxServices: [
          {
            code: "waves-base",
            label: "基础数据服务",
            topics: ["ShopSecretConfigChanged"],
          },
        ],
      },
    }
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(
      new Response(JSON.stringify(payload), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    )

    const result = await getOpsEventsCatalog()
    expect(fetchSpy).toHaveBeenCalledWith(
      "/api/ops/events/catalog",
      expect.objectContaining({ credentials: "same-origin" }),
    )
    expect(result).toEqual(payload.data)
  })

  it("getOpsEventsCatalog rejects unexpected extra fields via strict schema", async () => {
    const badPayload = {
      code: 200,
      message: "success",
      data: {
        dltServices: [
          {
            code: "waves-trade",
            label: "交易服务",
            topics: [],
            unexpectedField: true,
          },
        ],
        outboxServices: [],
      },
    }
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce(
      new Response(JSON.stringify(badPayload), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    )

    await expect(getOpsEventsCatalog()).rejects.toThrow()
  })
})
