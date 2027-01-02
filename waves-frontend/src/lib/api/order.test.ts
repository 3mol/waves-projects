import { createSalesOrder, listSalesOrders } from "@/lib/api/order"
import { afterEach, describe, expect, it, vi } from "vitest"

const orderPayload = {
  id: 1,
  salesOrderCode: "SO-001",
  platformOrderNo: "AMZ-12345",
  shopCode: "AMZ-US-1",
  salesPlatform: "AMAZON" as const,
  status: "PENDING" as const,
  totalAmount: "100.00",
  items: [{ platformSku: "PSKU-1", productSku: "SKU-1", quantity: 1, unitPrice: "100.00" }],
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
}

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

describe("order API 请求构造与解包", () => {
  it("listSalesOrders：透传分页、状态与 shopCode 筛选参数", async () => {
    const pagePayload = { content: [orderPayload], total: 1, page: 0, size: 20 }
    const fetchMock = stubFetchOk(pagePayload)

    await expect(listSalesOrders(0, 20, ["PENDING", "CONFIRMED"], "AMZ-US-1")).resolves.toEqual(
      pagePayload,
    )
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/sales-order?page=0&size=20&status=PENDING&status=CONFIRMED&shopCode=AMZ-US-1",
    )
  })

  it("createSalesOrder：POST 请求体携带必填 shopCode 并解包", async () => {
    const fetchMock = stubFetchOk(orderPayload)
    const body = {
      salesOrderCode: "SO-001",
      platformOrderNo: "AMZ-12345",
      shopCode: "AMZ-US-1",
      salesPlatform: "AMAZON" as const,
      items: [{ platformSku: "PSKU-1", quantity: 1, unitPrice: 100 }],
    }

    const created = await createSalesOrder(body)
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/sales-order")
    expect(init?.method).toBe("POST")
    expect(init?.body).toBe(JSON.stringify(body))
    expect(created).toEqual(orderPayload)
  })
})
