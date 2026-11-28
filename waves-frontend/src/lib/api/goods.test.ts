import {
  createGoods,
  getGoods,
  listGoods,
  listGoodsBySku,
  updateGoodsStatus,
} from "@/lib/api/goods"
import { afterEach, describe, expect, it, vi } from "vitest"

// 直接 stub 全局 fetch（与 client.test.ts 同法）：同时覆盖路径拼接与 ResponseDto 解包

const goodsPayload = {
  id: 1,
  platformSku: "P-001",
  relatedSkuCode: null,
  relatedSkuName: null,
  salesId: "S-001",
  name: "测试商品",
  salesStatus: "ON_SALE",
  salesPlatform: "AMAZON",
  productAttributes: [],
  platformAttributes: [],
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-01T00:00:00",
}

const goodsPagePayload = { content: [goodsPayload], total: 1, page: 0, size: 20 }

function stubFetchOk(data: unknown) {
  // 显式声明 fetch 参数签名，让 mock.calls 元组带 input/init 类型供断言使用
  const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
    status: 200,
    json: async () => ({ code: 200, message: "ok", data }),
  }))
  vi.stubGlobal("fetch", fetchMock)
  return fetchMock
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe("goods API 请求构造与解包", () => {
  it("listGoods：默认分页参数拼进 query，解包返回 data 部分", async () => {
    const fetchMock = stubFetchOk(goodsPagePayload)
    await expect(listGoods()).resolves.toEqual(goodsPagePayload)
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/goods?page=0&size=20")
  })

  it("listGoods：自定义分页透传", async () => {
    const fetchMock = stubFetchOk(goodsPagePayload)
    await listGoods(3, 50)
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/goods?page=3&size=50")
  })

  it("getGoods：路径参数拼进 URL 片段", async () => {
    const fetchMock = stubFetchOk(goodsPayload)
    await getGoods(123)
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/goods/123")
    const init = fetchMock.mock.calls[0]?.[1]
    expect(init?.method).toBe("GET")
  })

  it("listGoodsBySku：skuCode 经 encodeURIComponent 编码", async () => {
    const fetchMock = stubFetchOk([goodsPayload])
    await listGoodsBySku("SKU/A 1")
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/goods/by-sku/SKU%2FA%201")
  })

  it("updateGoodsStatus：PUT 请求体 JSON 序列化并带写请求头", async () => {
    const fetchMock = stubFetchOk(goodsPayload)
    await updateGoodsStatus(1, "OFF_SALE")
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/goods/1/status")
    expect(init?.method).toBe("PUT")
    expect(init?.body).toBe(JSON.stringify({ salesStatus: "OFF_SALE" }))
    expect((init?.headers as Record<string, string>)["X-Requested-With"]).toBe("WavesUI")
  })

  it("createGoods：POST 请求体序列化与解包", async () => {
    const fetchMock = stubFetchOk(goodsPayload)
    const body = {
      platformSku: "P-001",
      salesId: "S-001",
      name: "测试商品",
      salesPlatform: "AMAZON",
    }
    const created = await createGoods(body)
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/goods")
    expect(init?.method).toBe("POST")
    expect(init?.body).toBe(JSON.stringify(body))
    expect(created).toEqual(goodsPayload)
  })
})
