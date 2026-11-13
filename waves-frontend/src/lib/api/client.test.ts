import { ApiError, apiGet } from "@/lib/api/client"
import { CategoryResponseSchema } from "@/lib/schemas/goods"
import { afterEach, describe, expect, it, vi } from "vitest"

function mockJsonResponse(body: unknown, status = 200) {
  return {
    status,
    json: async () => body,
  }
}

const categoryPayload = {
  id: 1,
  code: "CAT-001",
  name: "测试分类",
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-01T00:00:00",
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe("api client ResponseDto 解包", () => {
  it("code=200 时返回 data 部分", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => mockJsonResponse({ code: 200, message: "ok", data: categoryPayload })),
    )
    await expect(apiGet("/category/1", CategoryResponseSchema)).resolves.toEqual(categoryPayload)
  })

  it("业务错误码抛 ApiError，携带 code 与 message", async () => {
    // 后端 ResponseDto.error 的 data 恒为 null（字段总是出现）
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => mockJsonResponse({ code: 1001, message: "分类不存在", data: null })),
    )
    const error = await apiGet("/category/404", CategoryResponseSchema).catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(1001)
    expect(error.message).toBe("分类不存在")
  })

  it("响应结构不匹配契约（如字段类型漂移）抛 ApiError(-1)", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        mockJsonResponse({
          code: 200,
          message: "ok",
          data: { ...categoryPayload, id: "not-a-number" },
        }),
      ),
    )
    const error = await apiGet("/category/1", CategoryResponseSchema).catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(-1)
    expect(error.message).toContain("响应结构不匹配契约")
  })

  it("非 JSON 响应抛 ApiError(-1) 并携带 HTTP 状态", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => ({
        status: 502,
        json: async () => {
          throw new Error("Unexpected token < in JSON")
        },
      })),
    )
    const error = await apiGet("/category/1", CategoryResponseSchema).catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(-1)
    expect(error.httpStatus).toBe(502)
    expect(error.message).toContain("非 JSON")
  })

  it("网络不可达抛 ApiError(-1)", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new TypeError("Failed to fetch")
      }),
    )
    const error = await apiGet("/category/1", CategoryResponseSchema).catch((e) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(-1)
    expect(error.message).toContain("无法连接到后端")
  })
})
