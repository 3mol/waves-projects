import {
  cancelTransferOrder,
  dispatchFulfillment,
  listTransferFulfillments,
  listTransferOrders,
} from "@/lib/api/transfer"
import { afterEach, describe, expect, it, vi } from "vitest"

const fulfillmentPayload = {
  fulfillmentCode: "TF-001",
  status: "DISPATCHING",
  toWarehouseCode: "WH-002",
  channelCode: null,
  memberOrderCodes: ["TO-001"],
  remark: null,
  boxes: [],
  inboundLinks: [],
  allocations: [],
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
}

const transferOrderPagePayload = {
  content: [
    {
      id: 1,
      transferOrderCode: "TO-001",
      transferPlanCode: null,
      fromWarehouseCode: "WH-001",
      toWarehouseCode: "WH-002",
      status: "DRAFT",
      fulfillmentCode: null,
      outboundOrderCode: null,
      remark: null,
      labels: [],
      items: [
        {
          skuCode: "SKU-001",
          quantity: 10,
          dispatchedQuantity: 0,
          deliveredQuantity: 0,
          cancelledQuantity: 0,
        },
      ],
      boxes: [],
      confirmedAt: null,
      completedAt: null,
      cancelledAt: null,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    },
  ],
  total: 1,
  page: 0,
  size: 20,
}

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

describe("transfer API 多值查询参数", () => {
  it("listTransferOrders：statuses 以重复 key 追加（status=a&status=b）", async () => {
    const fetchMock = stubFetchOk(transferOrderPagePayload)
    await listTransferOrders(1, 10, ["DRAFT", "CONFIRMED"])
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/transfer-order?page=1&size=10&status=DRAFT&status=CONFIRMED",
    )
  })

  it("listTransferOrders：statuses 缺省时 query 只含分页，无空 status 参数", async () => {
    const fetchMock = stubFetchOk(transferOrderPagePayload)
    await listTransferOrders()
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/transfer-order?page=0&size=20")
  })

  it("listTransferFulfillments：多状态筛选并解包分页结构", async () => {
    const page = { content: [fulfillmentPayload], total: 1, page: 2, size: 5 }
    const fetchMock = stubFetchOk(page)
    await expect(listTransferFulfillments(2, 5, ["IN_TRANSIT", "COMPLETED"])).resolves.toEqual(page)
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/transfer-fulfillment?page=2&size=5&status=IN_TRANSIT&status=COMPLETED",
    )
  })
})

describe("transfer API 请求体序列化", () => {
  it("cancelTransferOrder：无 reason 时请求体为空（body 不发送）", async () => {
    const fetchMock = stubFetchOk(transferOrderPagePayload.content[0])
    await cancelTransferOrder("TO-001")
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/transfer-order/code/TO-001/cancel")
    expect(init?.method).toBe("PUT")
    expect(init?.body).toBeUndefined()
  })

  it("cancelTransferOrder：有 reason 时序列化为 { reason }", async () => {
    const fetchMock = stubFetchOk(transferOrderPagePayload.content[0])
    await cancelTransferOrder("TO-001", "计划有变")
    expect(fetchMock.mock.calls[0]?.[1]?.body).toBe(JSON.stringify({ reason: "计划有变" }))
  })

  it("dispatchFulfillment：交运请求体序列化并解包 DispatchResponse", async () => {
    const fetchMock = stubFetchOk({ shipmentCode: "SH-001", trackingNo: "TRK-9" })
    const request = {
      boxCodes: ["BOX-001"],
      channelCode: "CH-EXPRESS",
      destinationCountry: "US",
    }
    const result = await dispatchFulfillment("TF-001", request)
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/transfer-fulfillment/code/TF-001/dispatch")
    expect(init?.method).toBe("POST")
    expect(init?.body).toBe(JSON.stringify(request))
    expect(result).toEqual({ shipmentCode: "SH-001", trackingNo: "TRK-9" })
  })
})
