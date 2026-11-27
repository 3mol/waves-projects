import {
  ApiError,
  DEFAULT_UNAUTHORIZED_MESSAGE,
  apiFetchRaw,
  apiGet,
  apiPost,
  setForbiddenHandler,
  setUnauthorizedHandler,
} from "@/lib/api/client"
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
  setUnauthorizedHandler(null)
  setForbiddenHandler(null)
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

  it("自动附加 same-origin credentials 与写请求 X-Requested-With 头", async () => {
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) =>
      mockJsonResponse({ code: 200, message: "ok", data: categoryPayload }),
    )
    vi.stubGlobal("fetch", fetchMock)

    await apiGet("/category/1", CategoryResponseSchema)
    const getInit = fetchMock.mock.calls[0]?.[1]
    expect(getInit?.credentials).toBe("same-origin")
    expect((getInit?.headers as Record<string, string>)["X-Requested-With"]).toBeUndefined()

    await apiPost("/category", CategoryResponseSchema, { code: "CAT-1" })
    const postInit = fetchMock.mock.calls[1]?.[1]
    expect(postInit?.credentials).toBe("same-origin")
    expect((postInit?.headers as Record<string, string>)["X-Requested-With"]).toBe("WavesUI")
  })

  it("HTTP 401 透传服务端 message 触发未认证回调，HTTP 403 仅触发无权回调而不踢出登录", async () => {
    const onUnauth = vi.fn()
    const onForbidden = vi.fn()
    setUnauthorizedHandler(onUnauth)
    setForbiddenHandler(onForbidden)

    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        mockJsonResponse({ code: 401, message: "未登录或会话已失效", data: null }, 401),
      ),
    )
    await expect(apiGet("/category/1", CategoryResponseSchema)).rejects.toBeInstanceOf(ApiError)
    expect(onUnauth).toHaveBeenCalledTimes(1)
    expect(onUnauth).toHaveBeenLastCalledWith("未登录或会话已失效")
    expect(onForbidden).not.toHaveBeenCalled()

    // skipAuthRedirect=true 时不触发全局未认证回调
    await expect(
      apiGet("/auth/me", CategoryResponseSchema, { skipAuthRedirect: true }),
    ).rejects.toBeInstanceOf(ApiError)
    expect(onUnauth).toHaveBeenCalledTimes(1)

    // 非 JSON 的 401 响应回退默认提示并透传给回调
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => ({
        status: 401,
        json: async () => {
          throw new Error("not json")
        },
      })),
    )
    await expect(apiGet("/category/1", CategoryResponseSchema)).rejects.toMatchObject({
      code: 401,
      httpStatus: 401,
      message: DEFAULT_UNAUTHORIZED_MESSAGE,
    })
    expect(onUnauth).toHaveBeenCalledTimes(2)
    expect(onUnauth).toHaveBeenLastCalledWith(DEFAULT_UNAUTHORIZED_MESSAGE)

    // apiFetchRaw 401 也能解析 JSON 中的 message
    const raw401Payload = { code: 401, message: "会话已被管理员注销", data: null }
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => ({
        status: 401,
        clone: () => ({ json: async () => raw401Payload }),
      })),
    )
    await apiFetchRaw("/task/T-1/input")
    expect(onUnauth).toHaveBeenCalledTimes(3)
    expect(onUnauth).toHaveBeenLastCalledWith("会话已被管理员注销")

    vi.stubGlobal(
      "fetch",
      vi.fn(async () => mockJsonResponse({ code: 403, message: "无权访问", data: null }, 403)),
    )
    await expect(apiGet("/category/1", CategoryResponseSchema)).rejects.toBeInstanceOf(ApiError)
    expect(onUnauth).toHaveBeenCalledTimes(3)
    expect(onForbidden).toHaveBeenCalledWith("无权访问")
  })
})
