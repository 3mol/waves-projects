import {
  FulfillmentOrderListSchema,
  FulfillmentOrderResponseSchema,
  PackageListSchema,
  PackageResponseSchema,
  SalesOrderResponseSchema,
} from "@/lib/schemas/order"
import { describe, expect, it } from "vitest"

describe("order 域响应契约", () => {
  it("SalesOrderResponse 严格解析含平台映射与 BigDecimal", () => {
    const payload = {
      id: 1,
      salesOrderCode: "SO-001",
      platformOrderNo: "AMZ-12345",
      shopCode: "AMZ-US-1",
      salesPlatform: "AMAZON",
      status: "CONFIRMED",
      totalAmount: "299.90",
      items: [{ platformSku: "PSKU-1", productSku: "SKU-1", quantity: 2, unitPrice: "149.95" }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(SalesOrderResponseSchema.parse(payload)).toEqual(payload)
    expect(SalesOrderResponseSchema.safeParse({ ...payload, extra: 1 }).success).toBe(false)
    const { shopCode: _omit, ...withoutShop } = payload
    expect(SalesOrderResponseSchema.safeParse(withoutShop).success).toBe(false)
  })

  it("FulfillmentOrderResponse 与 List 严格解析含关联单据与包裹列表", () => {
    const pkg = {
      id: 10,
      packageCode: "PKG-001",
      fulfillmentOrderCode: "FO-001",
      weight: "1.25",
      shipmentCode: null,
      status: "CREATED",
      items: [{ skuCode: "SKU-1", quantity: 2 }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    const payload = {
      id: 5,
      fulfillmentOrderCode: "FO-001",
      salesOrderCode: "SO-001",
      warehouseCode: "WH-SZ",
      outboundOrderCode: "OB-FO-001",
      status: "PICKING",
      items: [{ skuCode: "SKU-1", quantity: 2 }],
      packages: [pkg],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(FulfillmentOrderResponseSchema.parse(payload)).toEqual(payload)
    expect(FulfillmentOrderListSchema.parse([payload])).toEqual([payload])
    expect(FulfillmentOrderResponseSchema.safeParse({ ...payload, extraField: true }).success).toBe(
      false,
    )
  })

  it("PackageResponse 允许 nullable weight/shipmentCode 并严格拒绝未知字段", () => {
    const payload = {
      id: 11,
      packageCode: "PKG-002",
      fulfillmentOrderCode: "FO-001",
      weight: null,
      shipmentCode: "SHP-PKG-002",
      status: "HANDED_OVER",
      items: [{ skuCode: "SKU-1", quantity: 1 }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(PackageResponseSchema.parse(payload)).toEqual(payload)
    expect(PackageListSchema.parse([payload])).toEqual([payload])
    expect(PackageResponseSchema.safeParse({ ...payload, unknown: "x" }).success).toBe(false)
  })
})
