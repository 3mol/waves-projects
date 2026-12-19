import {
  StatsFulfillmentResponseSchema,
  StatsInventoryValuationResponseSchema,
  StatsOverviewResponseSchema,
  StatsRebuildResultSchema,
  StatsShopsResponseSchema,
  StatsTopSkusResponseSchema,
  StatsTrendsResponseSchema,
  computeDeltaPercent,
  fillMissingTrendDates,
  formatPercent,
  resolveStatsDateRange,
} from "@/lib/schemas/stats"
import { describe, expect, it } from "vitest"

describe("stats schemas and pure helpers", () => {
  it("parses all 7 stats response schemas strictly and rejects extra fields", () => {
    const overview = {
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      receivableBase: "1000.0000",
      gmvEstimateBase: 1200,
      cogsBase: "400.0000",
      freightBase: 50,
      grossProfitBase: 550,
      grossMarginRate: "0.5500",
      orderCount: 10,
      orderUnits: 25,
      purchaseInBase: 600,
      purchaseReturnBase: 100,
      extraCostBase: 20,
      priceAdjustBase: -5,
      costAdjustBase: 12,
      inventoryTotalValueBase: 5000,
      inventoryTotalQty: 200,
      previous: {
        fromDate: "2026-12-06",
        toDate: "2026-12-12",
        receivableBase: 800,
        gmvEstimateBase: 900,
        cogsBase: 350,
        freightBase: 40,
        grossProfitBase: 410,
        grossMarginRate: 0.5125,
        orderCount: 8,
        orderUnits: 20,
      },
    }
    const parsedOv = StatsOverviewResponseSchema.safeParse(overview)
    expect(parsedOv.success).toBe(true)
    if (parsedOv.success) {
      expect(parsedOv.data.receivableBase).toBe(1000)
      expect(parsedOv.data.grossMarginRate).toBe(0.55)
    }
    expect(StatsOverviewResponseSchema.safeParse({ ...overview, extra: 1 }).success).toBe(false)

    const trends = {
      fromDate: "2026-12-18",
      toDate: "2026-12-19",
      points: [
        {
          statDate: "2026-12-19",
          receivableBase: 100,
          gmvEstimateBase: 120,
          cogsBase: 40,
          freightBase: 10,
          grossProfitBase: 50,
          orderCount: 2,
          orderUnits: 3,
        },
      ],
    }
    expect(StatsTrendsResponseSchema.safeParse(trends).success).toBe(true)
    expect(StatsTrendsResponseSchema.safeParse({ ...trends, drift: true }).success).toBe(false)

    const shops = {
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      salesPlatform: "AMAZON",
      totalGmvEstimateBase: 800,
      totalOrderCount: 4,
      totalOrderUnits: 10,
      shops: [
        {
          salesPlatform: "AMAZON",
          shopCode: "AMZ-1",
          orderCount: 4,
          orderUnits: 10,
          gmvEstimateBase: 800,
          averageOrderValueBase: 200,
          shareRate: 1,
        },
      ],
    }
    expect(StatsShopsResponseSchema.safeParse(shops).success).toBe(true)
    expect(StatsShopsResponseSchema.safeParse({ ...shops, foo: "bar" }).success).toBe(false)

    const topSkus = {
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      dimension: "PLATFORM_SKU",
      sort: "revenue",
      limit: 20,
      items: [{ skuKey: "PSKU-1", salesQty: 5, revenueBase: 250, cogsBase: 0, adjustBase: 0 }],
    }
    expect(StatsTopSkusResponseSchema.safeParse(topSkus).success).toBe(true)
    expect(StatsTopSkusResponseSchema.safeParse({ ...topSkus, extra: 0 }).success).toBe(false)

    const valuation = {
      warehouseCode: null,
      totalOnHandQty: 10,
      totalCostBase: 500,
      skuCount: 1,
      warehouses: [
        { warehouseCode: "WH-1", skuCount: 1, onHandQty: 10, totalCostBase: 500, shareRate: 1 },
      ],
      items: {
        content: [
          {
            warehouseCode: "WH-1",
            skuCode: "SKU-1",
            onHandQty: 10,
            totalCostBase: 500,
            movingAvgUnitCost: "50.000000",
            lastLedgerSeq: 3,
            lastEventAt: "2026-12-19T10:00:00",
          },
        ],
        total: 1,
        page: 0,
        size: 20,
      },
    }
    expect(StatsInventoryValuationResponseSchema.safeParse(valuation).success).toBe(true)
    expect(StatsInventoryValuationResponseSchema.safeParse({ ...valuation, x: 1 }).success).toBe(
      false,
    )

    const fulfillment = {
      fromDate: "2026-12-13",
      toDate: "2026-12-19",
      shipmentsCompletedCount: 2,
      transfersCompletedCount: 1,
      transferItemsQty: 15,
      purchaseInBase: 500,
      purchaseReturnBase: 100,
      netPurchaseBase: 400,
      extraCostBase: 20,
      priceAdjustBase: -5,
    }
    expect(StatsFulfillmentResponseSchema.safeParse(fulfillment).success).toBe(true)
    expect(StatsFulfillmentResponseSchema.safeParse({ ...fulfillment, y: 2 }).success).toBe(false)

    const rebuild = {
      fromDate: null,
      toDate: null,
      fullRebuild: true,
      replayedFacts: 42,
      durationMs: 18,
    }
    expect(StatsRebuildResultSchema.safeParse(rebuild).success).toBe(true)
    expect(StatsRebuildResultSchema.safeParse({ ...rebuild, z: 3 }).success).toBe(false)
  })

  it("computes date ranges, delta percentages, percent formatting, and fills missing trend dates", () => {
    const anchor = new Date(2026, 11, 19)
    expect(resolveStatsDateRange("7d", anchor)).toEqual({ from: "2026-12-13", to: "2026-12-19" })
    expect(resolveStatsDateRange("30d", anchor)).toEqual({ from: "2026-11-20", to: "2026-12-19" })
    expect(resolveStatsDateRange("90d", anchor)).toEqual({ from: "2026-09-21", to: "2026-12-19" })

    expect(computeDeltaPercent(120, 100)).toBeCloseTo(20, 4)
    expect(computeDeltaPercent(50, 0)).toBeNull()
    expect(formatPercent(0.256)).toBe("25.6%")

    const filled = fillMissingTrendDates("2026-12-17", "2026-12-19", [
      {
        statDate: "2026-12-18",
        receivableBase: 300,
        gmvEstimateBase: 350,
        cogsBase: 100,
        freightBase: 20,
        grossProfitBase: 180,
        orderCount: 3,
        orderUnits: 6,
      },
    ])
    expect(filled.map((p) => p.statDate)).toEqual(["2026-12-17", "2026-12-18", "2026-12-19"])
    expect(filled[0]?.receivableBase).toBe(0)
    expect(filled[1]?.grossProfitBase).toBe(180)
    expect(filled[2]?.orderCount).toBe(0)
  })
})
