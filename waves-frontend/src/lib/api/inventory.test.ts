import {
  adjustInventory,
  deleteShopSkuInventoryRule,
  getInventory,
  getShopInventoryRule,
  listCentralInventory,
  listCrossPoolOverlaps,
  listInboundOrders,
  listLogicalInventory,
  listLogicalInventoryFlows,
  listSellableInventory,
  listShopInventoryRules,
  listShopSkuInventoryRules,
  listWarehouses,
  reconcileChannelInventory,
  upsertShopInventoryRule,
  upsertShopSkuInventoryRule,
} from "@/lib/api/inventory"
import type { AdjustmentRequest } from "@/lib/schemas/inventory"
import { afterEach, describe, expect, it, vi } from "vitest"

const warehousePayload = {
  id: 1,
  code: "WH-001",
  name: "主仓",
  address: "上海市",
  type: "SELF_OWNED",
  status: 1,
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
}

const warehousePagePayload = { content: [warehousePayload], total: 1, page: 0, size: 20 }

const inboundPagePayload = {
  content: [
    {
      id: 4,
      inboundOrderCode: "IN-001",
      warehouseCode: "WH-001",
      sourceType: "PURCHASE_RECEIVE",
      sourceCode: "PO-001",
      status: "PROCESSING",
      items: [{ skuCode: "SKU-001", quantity: 20 }],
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

describe("inventory API 查询参数过滤", () => {
  it("listWarehouses：type 缺省时 query 只含分页（undefined 不落 URL）", async () => {
    const fetchMock = stubFetchOk(warehousePagePayload)
    await listWarehouses()
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/warehouse?page=0&size=20")
  })

  it("listWarehouses：传 type 时拼接进 query 并解包分页", async () => {
    const fetchMock = stubFetchOk(warehousePagePayload)
    await expect(listWarehouses(1, 10, "OVERSEAS")).resolves.toEqual(warehousePagePayload)
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/warehouse?page=1&size=10&type=OVERSEAS")
  })

  it("listInboundOrders：statuses 以重复 key 追加", async () => {
    const fetchMock = stubFetchOk(inboundPagePayload)
    await listInboundOrders(0, 20, ["PROCESSING"])
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/inbound-order?page=0&size=20&status=PROCESSING")
  })

  it("getInventory：仓库与 SKU 语义键拼进路径片段", async () => {
    const inventoryPayload = {
      id: 2,
      warehouseCode: "WH-001",
      skuCode: "SKU-001",
      availableQty: 100,
      lockedQty: 0,
      inTransitQty: 0,
      unavailableQty: 0,
      totalQty: 100,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    const fetchMock = stubFetchOk(inventoryPayload)
    await expect(getInventory("WH-001", "SKU-001")).resolves.toEqual(inventoryPayload)
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/inventory/WH-001/SKU-001")
  })
})

describe("inventory API 请求体序列化与 null 解包", () => {
  it("adjustInventory：调整请求体 JSON 序列化，data=null 解包为 null", async () => {
    const fetchMock = stubFetchOk(null)
    const body: AdjustmentRequest = {
      warehouseCode: "WH-001",
      skuCode: "SKU-001",
      qtyType: "AVAILABLE",
      quantity: -5,
      referenceCode: "ADJ-001",
      referenceType: "MANUAL",
    }
    await expect(adjustInventory(body)).resolves.toBeNull()
    const [path, init] = fetchMock.mock.calls[0] ?? []
    expect(path).toBe("/api/inventory/adjustment")
    expect(init?.method).toBe("POST")
    expect(init?.body).toBe(JSON.stringify(body))
  })
})

describe("inventory 店铺库存规则与仓库国家/区域 API", () => {
  it("listWarehouses 支持 countryCode 与 regionCode 筛选参数", async () => {
    const fetchMock = stubFetchOk(warehousePagePayload)
    await listWarehouses(0, 20, "OVERSEAS", "US", "NA")
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "/api/warehouse?page=0&size=20&type=OVERSEAS&countryCode=US&regionCode=NA",
    )
  })

  it("店铺库存规则查询与保存路由及方法正确", async () => {
    const rule = {
      id: 1,
      shopCode: "AMZ-US-01",
      logicalStockMode: "SHARED_POOL",
      shareRatio: 0.6,
      sellableSource: "LOGICAL",
      warehouseRegions: ["NA"],
      warehouseCodes: [],
      safetyStock: 5,
      reportEnabled: true,
      configured: true,
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    const listMock = stubFetchOk([rule])
    expect(await listShopInventoryRules()).toHaveLength(1)
    expect(String(listMock.mock.calls[0]?.[0])).toBe("/api/inventory/shop-rules")

    const getMock = stubFetchOk(rule)
    await getShopInventoryRule("AMZ-US-01")
    expect(String(getMock.mock.calls[0]?.[0])).toBe("/api/inventory/shop-rules/AMZ-US-01")

    const putMock = stubFetchOk(rule)
    await upsertShopInventoryRule("AMZ-US-01", {
      logicalStockMode: "SHARED_POOL",
      shareRatio: 0.6,
      sellableSource: "LOGICAL",
      warehouseRegions: ["NA"],
      warehouseCodes: [],
      safetyStock: 5,
      reportEnabled: true,
    })
    expect(String(putMock.mock.calls[0]?.[0])).toBe("/api/inventory/shop-rules/AMZ-US-01")
    expect(putMock.mock.calls[0]?.[1]?.method).toBe("PUT")
  })

  it("SKU 级覆写与渠道库存查询/对账 API 路由及参数正确", async () => {
    const skuRule = {
      id: 1,
      shopCode: "SHOP-A",
      skuCode: "SKU-1",
      modeOverride: "EXCLUSIVE",
      exclusiveQuota: 50,
      exclusivePriority: 10,
      shareRatioOverride: null,
      safetyStockOverride: 2,
      reportEnabledOverride: true,
      createdAt: null,
      updatedAt: null,
    }
    const listSkuMock = stubFetchOk([skuRule])
    expect(await listShopSkuInventoryRules("SHOP-A", "SKU-1")).toEqual([skuRule])
    expect(String(listSkuMock.mock.calls[0]?.[0])).toBe(
      "/api/inventory/shop-sku-rules?shopCode=SHOP-A&skuCode=SKU-1",
    )

    const putSkuMock = stubFetchOk(skuRule)
    await upsertShopSkuInventoryRule("SHOP-A", "SKU-1", {
      modeOverride: "EXCLUSIVE",
      exclusiveQuota: 50,
      exclusivePriority: 10,
    })
    expect(String(putSkuMock.mock.calls[0]?.[0])).toBe("/api/inventory/shop-sku-rules/SHOP-A/SKU-1")
    expect(putSkuMock.mock.calls[0]?.[1]?.method).toBe("PUT")

    const delSkuMock = stubFetchOk(null)
    await expect(deleteShopSkuInventoryRule("SHOP-A", "SKU-1")).resolves.toBeNull()
    expect(delSkuMock.mock.calls[0]?.[1]?.method).toBe("DELETE")

    const centralMock = stubFetchOk({ content: [], total: 0, page: 0, size: 20 })
    await listCentralInventory(0, 20, { skuCode: "SKU-1", warehouseRegions: ["NA", "EU"] })
    expect(String(centralMock.mock.calls[0]?.[0])).toBe(
      "/api/inventory/channel/central?page=0&size=20&skuCode=SKU-1&warehouseRegions=NA&warehouseRegions=EU",
    )

    const logicalMock = stubFetchOk({ content: [], total: 0, page: 0, size: 20 })
    await listLogicalInventory(0, 20, { shopCode: "SHOP-A", scopeKey: "GLOBAL" })
    expect(String(logicalMock.mock.calls[0]?.[0])).toBe(
      "/api/inventory/channel/logical?page=0&size=20&shopCode=SHOP-A&scopeKey=GLOBAL",
    )

    const flowMock = stubFetchOk({ content: [], total: 0, page: 0, size: 10 })
    await listLogicalInventoryFlows(0, 10, { skuCode: "SKU-1" })
    expect(String(flowMock.mock.calls[0]?.[0])).toBe(
      "/api/inventory/channel/logical/flows?page=0&size=10&skuCode=SKU-1",
    )

    const overlapMock = stubFetchOk([])
    expect(await listCrossPoolOverlaps()).toEqual([])
    expect(String(overlapMock.mock.calls[0]?.[0])).toBe("/api/inventory/channel/overlaps")

    const sellablePayload = {
      snapshots: { content: [], total: 0, page: 0, size: 20 },
      crossPoolWarnings: [],
    }
    const sellableMock = stubFetchOk(sellablePayload)
    expect(await listSellableInventory(0, 20, { shopCode: "SHOP-A" })).toEqual(sellablePayload)
    expect(String(sellableMock.mock.calls[0]?.[0])).toBe(
      "/api/inventory/channel/sellable?page=0&size=20&shopCode=SHOP-A",
    )

    const reconcileResp = {
      triggeredSkus: 1,
      recalculatedSkus: 1,
      dispatchedReports: 1,
      skippedReports: 0,
      failedSkus: [],
    }
    const recMock = stubFetchOk(reconcileResp)
    expect(await reconcileChannelInventory({ skuCode: "SKU-1", forceReport: true })).toEqual(
      reconcileResp,
    )
    expect(String(recMock.mock.calls[0]?.[0])).toBe("/api/inventory/channel/reconcile")
    expect(recMock.mock.calls[0]?.[1]?.method).toBe("POST")
  })
})
