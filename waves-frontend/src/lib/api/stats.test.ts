import {
  getStatsFulfillment,
  getStatsInventoryValuation,
  getStatsOverview,
  getStatsShops,
  getStatsTopSkus,
  getStatsTrends,
  triggerStatsRebuild,
} from "@/lib/api/stats"
import { afterEach, describe, expect, it, vi } from "vitest"

function mockJsonResponse(data: unknown) {
  return vi.fn().mockResolvedValue(
    new Response(JSON.stringify({ code: 200, message: "ok", data }), {
      status: 200,
      headers: { "Content-Type": "application/json" },
    }),
  )
}

describe("stats API client", () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it("calls all 7 gateway stats endpoints with expected query parameters", async () => {
    const ovData = {
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      receivableBase: 100,
      gmvEstimateBase: 120,
      cogsBase: 40,
      freightBase: 10,
      grossProfitBase: 50,
      grossMarginRate: 0.5,
      orderCount: 1,
      orderUnits: 2,
      purchaseInBase: 0,
      purchaseReturnBase: 0,
      extraCostBase: 0,
      priceAdjustBase: 0,
      costAdjustBase: 0,
      inventoryTotalValueBase: 300,
      inventoryTotalQty: 5,
      previous: {
        fromDate: "2026-12-06",
        toDate: "2026-12-12",
        receivableBase: 0,
        gmvEstimateBase: 0,
        cogsBase: 0,
        freightBase: 0,
        grossProfitBase: 0,
        grossMarginRate: 0,
        orderCount: 0,
        orderUnits: 0,
      },
    }
    const f1 = mockJsonResponse(ovData)
    vi.stubGlobal("fetch", f1)
    expect((await getStatsOverview("2026-12-13", "2026-12-19")).grossProfitBase).toBe(50)
    expect(f1.mock.calls[0]?.[0]).toBe("/api/stats/overview?from=2026-12-13&to=2026-12-19")

    const f2 = mockJsonResponse({ fromDate: "2026-12-13", toDate: "2026-12-19", points: [] })
    vi.stubGlobal("fetch", f2)
    await getStatsTrends("2026-12-13", "2026-12-19")
    expect(f2.mock.calls[0]?.[0]).toBe("/api/stats/trends?from=2026-12-13&to=2026-12-19")

    const f3 = mockJsonResponse({
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      salesPlatform: "AMAZON",
      totalGmvEstimateBase: 0,
      totalOrderCount: 0,
      totalOrderUnits: 0,
      shops: [],
    })
    vi.stubGlobal("fetch", f3)
    await getStatsShops({ from: "2026-12-13", to: "2026-12-19", salesPlatform: "AMAZON" })
    expect(f3.mock.calls[0]?.[0]).toBe(
      "/api/stats/shops?from=2026-12-13&to=2026-12-19&salesPlatform=AMAZON",
    )

    const f4 = mockJsonResponse({
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      dimension: "SKU",
      sort: "cogs",
      limit: 10,
      items: [],
    })
    vi.stubGlobal("fetch", f4)
    await getStatsTopSkus({
      from: "2026-12-13",
      to: "2026-12-19",
      dimension: "SKU",
      sort: "cogs",
      limit: 10,
    })
    expect(f4.mock.calls[0]?.[0]).toBe(
      "/api/stats/skus/top?from=2026-12-13&to=2026-12-19&dimension=SKU&sort=cogs&limit=10",
    )

    const f5 = mockJsonResponse({
      warehouseCode: "WH-1",
      totalOnHandQty: 0,
      totalCostBase: 0,
      skuCount: 0,
      warehouses: [],
      items: { content: [], total: 0, page: 1, size: 10 },
    })
    vi.stubGlobal("fetch", f5)
    await getStatsInventoryValuation({ warehouseCode: "WH-1", page: 1, size: 10 })
    expect(f5.mock.calls[0]?.[0]).toBe(
      "/api/stats/inventory-valuation?warehouseCode=WH-1&page=1&size=10",
    )

    const f6 = mockJsonResponse({
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      shipmentsCompletedCount: 0,
      transfersCompletedCount: 0,
      transferItemsQty: 0,
      purchaseInBase: 0,
      purchaseReturnBase: 0,
      netPurchaseBase: 0,
      extraCostBase: 0,
      priceAdjustBase: 0,
    })
    vi.stubGlobal("fetch", f6)
    await getStatsFulfillment("2026-12-13", "2026-12-19")
    expect(f6.mock.calls[0]?.[0]).toBe("/api/stats/fulfillment?from=2026-12-13&to=2026-12-19")

    const f7 = mockJsonResponse({
      fromDate: null,
      toDate: null,
      fullRebuild: true,
      replayedFacts: 5,
      durationMs: 3,
    })
    vi.stubGlobal("fetch", f7)
    const rebuildRes = await triggerStatsRebuild()
    expect(rebuildRes.fullRebuild).toBe(true)
    expect(f7.mock.calls[0]?.[0]).toBe("/api/stats/admin/rebuild")
    expect(f7.mock.calls[0]?.[1]?.method).toBe("POST")
  })
})
