import {
  listInventoryReportRecords,
  listInventoryReportStates,
  listMockPlatformStocks,
} from "@/lib/api/sync"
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

describe("sync 可售上报 API 客户端", () => {
  it("正确构造 states / records / mock-platform-stock 请求参数并严格解析响应", async () => {
    const emptyPage = { content: [], total: 0, page: 0, size: 20 }
    const statesMock = stubFetchOk(emptyPage)
    await listInventoryReportStates(0, 20, {
      shopCode: "SHOP-A",
      platformSku: "PSKU-1",
      salesPlatform: "AMAZON",
    })
    expect(String(statesMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/inventory-reports/states?page=0&size=20&shopCode=SHOP-A&platformSku=PSKU-1&salesPlatform=AMAZON",
    )

    const recordsMock = stubFetchOk(emptyPage)
    await listInventoryReportRecords(1, 10, {
      shopCode: "SHOP-A",
      status: "SKIPPED_STALE",
    })
    expect(String(recordsMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/inventory-reports/records?page=1&size=10&shopCode=SHOP-A&status=SKIPPED_STALE",
    )

    const mockList = [
      {
        shopCode: "SHOP-A",
        platformSku: "PSKU-1",
        skuCode: "SKU-1",
        salesPlatform: "AMAZON",
        sellableQty: 40,
        reportVersion: 2,
        externalRequestId: "MOCK-REP-2",
        updatedAt: "2026-12-08T10:00:00",
      },
    ]
    const stockMock = stubFetchOk(mockList)
    await expect(
      listMockPlatformStocks({ shopCode: "SHOP-A", platformSku: "PSKU-1" }),
    ).resolves.toEqual(mockList)
    expect(String(stockMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/inventory-reports/mock-platform-stock?shopCode=SHOP-A&platformSku=PSKU-1",
    )
  })
})
