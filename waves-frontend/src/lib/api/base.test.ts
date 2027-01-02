import {
  createDictItem,
  createDictType,
  createShop,
  getShopByCode,
  listActiveShops,
  listDictItems,
  listDictOptions,
  listDictTypes,
  listShops,
  updateDictItem,
  updateDictType,
  updateShop,
  updateShopSecretConfig,
  validateDictCodes,
} from "@/lib/api/base"
import { afterEach, describe, expect, it, vi } from "vitest"

function stubFetchOk(data: unknown) {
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

describe("base 数据字典 API 封装", () => {
  it("listDictTypes 仅在传入筛选条件时附带查询参数", async () => {
    const fetchMock = stubFetchOk({ content: [], total: 0, page: 0, size: 20 })
    await listDictTypes(0, 20)
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/types?page=0&size=20")

    await listDictTypes(1, 10, { status: 1, keyword: " COUNTRY " })
    expect(String(fetchMock.mock.calls[1]?.[0])).toBe(
      "/api/base/dicts/types?page=1&size=10&status=1&keyword=COUNTRY",
    )
  })

  it("字典类型与字典项增改、选项查询及批量校验路由与载荷正确", async () => {
    const typePayload = {
      id: 1,
      code: "COUNTRY_CODE",
      name: "国家",
      description: "",
      builtIn: false,
      status: 1,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    const itemPayload = {
      id: 2,
      dictTypeCode: "COUNTRY_CODE",
      itemCode: "US",
      itemLabel: "美国",
      sortOrder: 10,
      extraJson: null,
      status: 1,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }

    const createTypeMock = stubFetchOk(typePayload)
    await createDictType({ code: "COUNTRY_CODE", name: "国家" })
    expect(String(createTypeMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/types")
    expect(createTypeMock.mock.calls[0]?.[1]?.method).toBe("POST")

    const updateTypeMock = stubFetchOk(typePayload)
    await updateDictType("COUNTRY_CODE", { name: "国家V2", status: 1 })
    expect(String(updateTypeMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/types/COUNTRY_CODE")
    expect(updateTypeMock.mock.calls[0]?.[1]?.method).toBe("PUT")

    const listItemsMock = stubFetchOk([itemPayload])
    await listDictItems("COUNTRY_CODE", 1)
    expect(String(listItemsMock.mock.calls[0]?.[0])).toBe(
      "/api/base/dicts/COUNTRY_CODE/items?status=1",
    )

    const createItemMock = stubFetchOk(itemPayload)
    await createDictItem("COUNTRY_CODE", { itemCode: "US", itemLabel: "美国", sortOrder: 10 })
    expect(String(createItemMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/COUNTRY_CODE/items")
    expect(createItemMock.mock.calls[0]?.[1]?.method).toBe("POST")

    const updateItemMock = stubFetchOk(itemPayload)
    await updateDictItem("COUNTRY_CODE", "US", { itemLabel: "美国", sortOrder: 10, status: 1 })
    expect(String(updateItemMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/COUNTRY_CODE/items/US")
    expect(updateItemMock.mock.calls[0]?.[1]?.method).toBe("PUT")

    const optionsMock = stubFetchOk([{ code: "US", label: "美国" }])
    const options = await listDictOptions("COUNTRY_CODE")
    expect(options).toEqual([{ code: "US", label: "美国" }])
    expect(String(optionsMock.mock.calls[0]?.[0])).toBe("/api/base/dicts/COUNTRY_CODE/options")

    const validateMock = stubFetchOk({
      typeCode: "COUNTRY_CODE",
      valid: false,
      invalidCodes: ["ZZ"],
    })
    const res = await validateDictCodes("COUNTRY_CODE", ["US", "ZZ"])
    expect(res.valid).toBe(false)
    expect(String(validateMock.mock.calls[0]?.[0])).toBe(
      "/api/base/dicts/COUNTRY_CODE/validate?codes=US%2CZZ",
    )
  })
})

describe("base 店铺主数据 API 封装", () => {
  it("店铺查询、启用列表与增改路由及查询参数正确", async () => {
    const shopPayload = {
      id: 1,
      shopCode: "AMZ-US-01",
      shopName: "Amazon 主店",
      salesPlatform: "AMAZON",
      countryCode: "US",
      status: 1,
      platformConfigJson: null,
      secretConfig: {
        authorized: true,
        secret: { type: "MEDUSA", secretApiKey: "sk_a****9z", baseUrl: null },
      },
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }

    const listMock = stubFetchOk({ content: [shopPayload], total: 1, page: 0, size: 20 })
    await listShops(0, 20, { salesPlatform: "AMAZON", status: 1, keyword: " AMZ " })
    expect(String(listMock.mock.calls[0]?.[0])).toBe(
      "/api/base/shops?page=0&size=20&salesPlatform=AMAZON&status=1&keyword=AMZ",
    )

    const activeMock = stubFetchOk([shopPayload])
    const active = await listActiveShops()
    expect(active).toHaveLength(1)
    expect(String(activeMock.mock.calls[0]?.[0])).toBe("/api/base/shops/active")

    const getMock = stubFetchOk(shopPayload)
    await getShopByCode("AMZ-US-01")
    expect(String(getMock.mock.calls[0]?.[0])).toBe("/api/base/shops/AMZ-US-01")

    const createMock = stubFetchOk(shopPayload)
    await createShop({ shopCode: "AMZ-US-01", shopName: "Amazon 主店", salesPlatform: "AMAZON" })
    expect(String(createMock.mock.calls[0]?.[0])).toBe("/api/base/shops")
    expect(createMock.mock.calls[0]?.[1]?.method).toBe("POST")

    const updateMock = stubFetchOk(shopPayload)
    await updateShop("AMZ-US-01", {
      shopName: "Amazon 主店V2",
      salesPlatform: "AMAZON",
      status: 1,
    })
    expect(String(updateMock.mock.calls[0]?.[0])).toBe("/api/base/shops/AMZ-US-01")
    expect(updateMock.mock.calls[0]?.[1]?.method).toBe("PUT")

    const secretMock = stubFetchOk(shopPayload)
    await updateShopSecretConfig("MEDUSA", {
      authorized: true,
      secret: { type: "MEDUSA", secretApiKey: "sk_live_123456", baseUrl: null },
    })
    expect(String(secretMock.mock.calls[0]?.[0])).toBe("/api/base/shops/MEDUSA/secret-config")
    expect(secretMock.mock.calls[0]?.[1]?.method).toBe("PUT")
  })
})
