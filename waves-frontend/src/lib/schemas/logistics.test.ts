import {
  FreightResponseSchema,
  FreightTemplateResponseSchema,
  LogisticsChannelResponseSchema,
  MultiPackageShipmentResponseSchema,
  ShipmentResponseSchema,
} from "@/lib/schemas/logistics"
import { describe, expect, it } from "vitest"

describe("logistics 域响应契约", () => {
  it("ShipmentResponse 严格解析含事件流与可空运费重量", () => {
    const payload = {
      id: 1,
      shipmentCode: "SHP-001",
      packageCode: "PKG-001",
      channelCode: "CH-DHL",
      trackingNo: "DHL-2026-001",
      status: "IN_TRANSIT",
      freight: "38.50",
      currencyCode: "CNY",
      destinationCountry: "US",
      destinationZone: "US-WEST",
      weight: 1.5,
      logisticsAttributes: ["BATTERY"],
      events: [
        {
          id: 10,
          shipmentCode: "SHP-001",
          eventTime: "2026-11-22T10:00:00",
          location: "深圳",
          description: "已揽收",
          statusCode: "PICKED_UP",
        },
      ],
      createdAt: "2026-11-22T10:00:00",
      updatedAt: "2026-11-22T10:00:00",
    }
    expect(ShipmentResponseSchema.parse(payload)).toEqual(payload)
    expect(ShipmentResponseSchema.safeParse({ ...payload, extra: 1 }).success).toBe(false)
  })

  it("MultiPackageShipmentResponse 严格解析含箱清单及可空时间", () => {
    const payload = {
      id: 2,
      shipmentCode: "MPS-001",
      channelCode: "CH-AIR",
      trackingNo: "AIR-MPS-001",
      destinationWarehouseCode: "WH-US",
      destinationCountry: "US",
      destinationZone: "US-EAST",
      weight: "12.40",
      freight: null,
      currencyCode: "CNY",
      logisticsAttributes: [],
      status: "IN_TRANSIT",
      boxes: [
        {
          id: 101,
          boxCode: "BOX-1",
          transferOrderCode: "TO-001",
          status: "DISPATCHED",
          items: [{ id: 1001, skuCode: "SKU-1", quantity: 5 }],
          dispatchedAt: "2026-11-22T09:00:00",
          deliveredAt: null,
        },
      ],
      dispatchedAt: "2026-11-22T09:00:00",
      completedAt: null,
      createdAt: "2026-11-22T09:00:00",
      updatedAt: "2026-11-22T09:00:00",
    }
    expect(MultiPackageShipmentResponseSchema.parse(payload)).toEqual(payload)
    expect(
      MultiPackageShipmentResponseSchema.safeParse({ ...payload, unexpected: true }).success,
    ).toBe(false)
  })

  it("LogisticsChannelResponse、FreightTemplateResponse 与 FreightResponse 严格解析", () => {
    const channel = {
      id: 3,
      code: "CH-YTO",
      name: "圆通国际",
      carrier: "YTO",
      type: "INTERNATIONAL_EXPRESS",
      supportedLogisticsAttributes: ["NORMAL", "MAGNETIC"],
      enabled: true,
      createdAt: "2026-11-22T09:00:00",
      updatedAt: "2026-11-22T09:00:00",
    }
    expect(LogisticsChannelResponseSchema.parse(channel)).toEqual(channel)
    expect(LogisticsChannelResponseSchema.safeParse({ ...channel, extra: 1 }).success).toBe(false)

    const template = {
      id: 4,
      code: "FT-US-01",
      channelCode: "CH-YTO",
      destinationZone: "US-WEST",
      firstWeight: "0.50",
      firstWeightPrice: 30,
      additionalWeight: "0.50",
      additionalWeightPrice: "12.00",
      createdAt: "2026-11-22T09:00:00",
      updatedAt: "2026-11-22T09:00:00",
    }
    expect(FreightTemplateResponseSchema.parse(template)).toEqual(template)
    expect(FreightTemplateResponseSchema.safeParse({ ...template, unknown: 1 }).success).toBe(false)

    const calc = {
      channelCode: "CH-YTO",
      destinationZone: "US-WEST",
      weight: 1.2,
      freight: "54.00",
      templateCode: "FT-US-01",
    }
    expect(FreightResponseSchema.parse(calc)).toEqual(calc)
    expect(FreightResponseSchema.safeParse({ ...calc, extra: "x" }).success).toBe(false)
  })
})
