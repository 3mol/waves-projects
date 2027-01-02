import {
  listExternalOrders,
  listExternalProducts,
  listFulfillmentWritebacks,
  listInventoryReportRecords,
  listInventoryReportStates,
  listMockPlatformStocks,
  listOrderCancels,
  listSyncCapabilities,
  replayExternalOrder,
  replayExternalOrdersBatch,
  replayExternalProduct,
  replayExternalProductsBatch,
  retryFulfillmentWriteback,
  retryOrderCancel,
  triggerProductSync,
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

  it("正确调用渠道中枢能力、文档查询/重放及回写查询/重试 API", async () => {
    const emptyPage = { content: [], total: 0, page: 0, size: 10 }
    const capsMock = stubFetchOk([
      {
        adapterName: "MedusaOrderPuller",
        capability: "PULL_ORDERS",
        platform: "INDEPENDENT",
        shopCode: "MEDUSA",
        enabled: true,
      },
    ])
    await listSyncCapabilities()
    expect(String(capsMock.mock.calls[0]?.[0])).toBe("/api/sync/capabilities")

    const triggerProdMock = stubFetchOk(4)
    await expect(triggerProductSync()).resolves.toBe(4)
    expect(String(triggerProdMock.mock.calls[0]?.[0])).toBe("/api/sync/products/trigger")

    const extOrdersMock = stubFetchOk(emptyPage)
    await listExternalOrders(0, 10, {
      shopCode: "MEDUSA",
      status: "FAILED",
      externalId: "ord_1",
    })
    expect(String(extOrdersMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/external-orders?page=0&size=10&shopCode=MEDUSA&status=FAILED&externalOrderId=ord_1",
    )

    const extProdsMock = stubFetchOk(emptyPage)
    await listExternalProducts(0, 10, { shopCode: "MEDUSA", externalId: "prod_1" })
    expect(String(extProdsMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/external-products?page=0&size=10&shopCode=MEDUSA&externalProductId=prod_1",
    )

    const orderDoc = {
      id: 1,
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      adapterName: "MedusaOrderPuller",
      externalOrderId: "ord_1",
      statusHint: null,
      paymentStatusHint: null,
      rawPayload: "{}",
      payloadHash: "h",
      projectionStatus: "PUBLISHED",
      mapperVersion: 1,
      mappedOrderCode: "MEDUSA-ord_1",
      targetEventId: "evt-1",
      replayCount: 1,
      lastReplayedAt: null,
      lastError: null,
      firstFetchedAt: "2026-12-26T10:00:00",
      lastFetchedAt: "2026-12-26T10:00:00",
      createdAt: "2026-12-26T10:00:00",
      updatedAt: "2026-12-26T10:00:00",
    }
    const replayOrdMock = stubFetchOk(orderDoc)
    await replayExternalOrder(1, true)
    expect(String(replayOrdMock.mock.calls[0]?.[0])).toBe("/api/sync/external-orders/1/replay")

    const prodDoc = {
      id: 2,
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      adapterName: "MedusaProductPuller",
      externalProductId: "prod_1",
      statusHint: null,
      rawPayload: "{}",
      payloadHash: "h",
      projectionStatus: "PUBLISHED",
      mapperVersion: 1,
      mappedSkuCount: 1,
      replayCount: 1,
      lastReplayedAt: null,
      lastError: null,
      firstFetchedAt: "2026-12-26T10:00:00",
      lastFetchedAt: "2026-12-26T10:00:00",
      createdAt: "2026-12-26T10:00:00",
      updatedAt: "2026-12-26T10:00:00",
    }
    const replayProdMock = stubFetchOk(prodDoc)
    await replayExternalProduct(2, false)
    expect(String(replayProdMock.mock.calls[0]?.[0])).toBe("/api/sync/external-products/2/replay")

    const batchRes = { matched: 1, published: 1, skipped: 0, failed: 0 }
    const batchOrdMock = stubFetchOk(batchRes)
    await replayExternalOrdersBatch({ shopCode: "MEDUSA", forceReplay: true })
    expect(String(batchOrdMock.mock.calls[0]?.[0])).toBe("/api/sync/external-orders/replay")

    const batchProdMock = stubFetchOk(batchRes)
    await replayExternalProductsBatch({ shopCode: "MEDUSA", forceReplay: true })
    expect(String(batchProdMock.mock.calls[0]?.[0])).toBe("/api/sync/external-products/replay")

    const fwMock = stubFetchOk(emptyPage)
    await listFulfillmentWritebacks(0, 10, {
      shopCode: "MEDUSA",
      status: "FAILED",
      packageCode: "PKG-1",
      salesOrderCode: "SO-1",
    })
    expect(String(fwMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/fulfillment-writebacks?page=0&size=10&shopCode=MEDUSA&status=FAILED&packageCode=PKG-1&salesOrderCode=SO-1",
    )

    const fwRetryMock = stubFetchOk({
      id: 3,
      packageCode: "PKG-1",
      salesOrderCode: "SO-1",
      platformOrderNo: "ord_1",
      fulfillmentOrderCode: "FO-1",
      shipmentCode: "SHP-1",
      channelCode: "DHL",
      trackingNo: "TRK-1",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      status: "SUCCESS",
      adapterName: "MedusaTrackingPusher",
      externalFulfillmentId: "ful_1",
      externalShipmentId: "ful_1",
      retryCount: 1,
      lastError: null,
      lastAttemptedAt: "2026-12-26T12:00:00",
      createdAt: "2026-12-26T12:00:00",
      updatedAt: "2026-12-26T12:00:00",
    })
    await retryFulfillmentWriteback("PKG-1")
    expect(String(fwRetryMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/fulfillment-writebacks/PKG-1/retry",
    )

    const ocMock = stubFetchOk(emptyPage)
    await listOrderCancels(0, 10, {
      shopCode: "MEDUSA",
      status: "FAILED",
      salesOrderCode: "SO-2",
    })
    expect(String(ocMock.mock.calls[0]?.[0])).toBe(
      "/api/sync/order-cancels?page=0&size=10&shopCode=MEDUSA&status=FAILED&salesOrderCode=SO-2",
    )

    const ocRetryMock = stubFetchOk({
      id: 4,
      salesOrderCode: "SO-2",
      platformOrderNo: "ord_2",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      reason: null,
      status: "SUCCESS",
      adapterName: "MedusaOrderCancelPusher",
      retryCount: 1,
      lastError: null,
      lastAttemptedAt: "2026-12-26T12:00:00",
      createdAt: "2026-12-26T12:00:00",
      updatedAt: "2026-12-26T12:00:00",
    })
    await retryOrderCancel("SO-2")
    expect(String(ocRetryMock.mock.calls[0]?.[0])).toBe("/api/sync/order-cancels/SO-2/retry")
  })
})
