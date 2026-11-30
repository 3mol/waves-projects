import {
  InboundOrderStatusSchema,
  InventoryQtyTypeSchema,
  InventoryTxTypeSchema,
  OutboundOrderStatusSchema,
  WarehouseTypeSchema,
} from "@/lib/schemas/common"
import {
  InboundOrderResponseSchema,
  InventoryResponseSchema,
  InventoryTransactionSchema,
  LogicalStockModeSchema,
  OutboundOrderResponseSchema,
  SellableStockSourceSchema,
  ShopInventoryRuleResponseSchema,
  WarehouseResponseSchema,
} from "@/lib/schemas/inventory"
import { describe, expect, it } from "vitest"

const warehousePayload = {
  id: 1,
  code: "WH-001",
  name: "主仓",
  address: "上海市",
  type: "SELF_OWNED",
  status: 1,
}

const inventoryPayload = {
  id: 2,
  warehouseCode: "WH-001",
  skuCode: "SKU-001",
  availableQty: 100,
  lockedQty: 10,
  inTransitQty: 5,
  unavailableQty: 0,
  totalQty: 115,
}

const transactionPayload = {
  id: 3,
  warehouseCode: "WH-001",
  skuCode: "SKU-001",
  txType: "ORDER_OUTBOUND",
  qtyType: "AVAILABLE",
  quantity: -5,
  balanceBefore: 100,
  balanceAfter: 95,
  referenceCode: "OUT-001",
  referenceType: "SALES_ORDER",
  createdAt: "2026-01-01T00:00:00",
}

const inboundPayload = {
  id: 4,
  inboundOrderCode: "IN-001",
  warehouseCode: "WH-001",
  sourceType: "PURCHASE_RECEIVE",
  sourceCode: "PO-001",
  status: "PROCESSING",
  items: [
    { skuCode: "SKU-001", quantity: 20 },
    { skuCode: "SKU-002", quantity: 5 },
  ],
}

const outboundPayload = {
  id: 5,
  outboundOrderCode: "OUT-001",
  warehouseCode: "WH-001",
  sourceType: "SALES_ORDER",
  sourceCode: "SO-001",
  status: "CONFIRMED",
  items: [{ skuCode: "SKU-001", quantity: 5, confirmedQuantity: 4 }],
}

describe("inventory 域响应契约", () => {
  it("WarehouseResponseSchema 解析真实形状，id 允许为 null", () => {
    expect(WarehouseResponseSchema.parse(warehousePayload)).toEqual(warehousePayload)
    expect(WarehouseResponseSchema.parse({ ...warehousePayload, id: null })).toEqual({
      ...warehousePayload,
      id: null,
    })
  })

  it("WarehouseResponseSchema：type 枚举外的值被拒绝", () => {
    const parsed = WarehouseResponseSchema.safeParse({ ...warehousePayload, type: "UNKNOWN" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("type")
    }
  })

  it("WarehouseResponseSchema.strict()：多余字段拒收", () => {
    expect(WarehouseResponseSchema.safeParse({ ...warehousePayload, extra: 1 }).success).toBe(false)
  })

  it("InventoryResponseSchema 解析真实形状", () => {
    expect(InventoryResponseSchema.parse(inventoryPayload)).toEqual(inventoryPayload)
  })

  it("InventoryResponseSchema：数量字段类型漂移（字符串）被拒绝", () => {
    const parsed = InventoryResponseSchema.safeParse({ ...inventoryPayload, availableQty: "100" })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("availableQty")
    }
  })

  it("InventoryResponseSchema.strict()：多余字段拒收", () => {
    expect(InventoryResponseSchema.safeParse({ ...inventoryPayload, extra: 1 }).success).toBe(false)
  })

  it("InventoryTransactionSchema 解析真实形状（负数数量与余额流水）", () => {
    expect(InventoryTransactionSchema.parse(transactionPayload)).toEqual(transactionPayload)
  })

  it("InventoryTransactionSchema：txType / qtyType 枚举外的值被拒绝", () => {
    const badTx = InventoryTransactionSchema.safeParse({ ...transactionPayload, txType: "MAGIC" })
    expect(badTx.success).toBe(false)
    if (!badTx.success) {
      expect(badTx.error.issues[0]?.path).toContain("txType")
    }

    const badQty = InventoryTransactionSchema.safeParse({ ...transactionPayload, qtyType: "FREE" })
    expect(badQty.success).toBe(false)
    if (!badQty.success) {
      expect(badQty.error.issues[0]?.path).toContain("qtyType")
    }
  })

  it("InboundOrderResponseSchema 解析真实形状（含 items 明细）", () => {
    expect(InboundOrderResponseSchema.parse(inboundPayload)).toEqual(inboundPayload)
  })

  it("InboundOrderResponseSchema：status 枚举外的值与 item 内多余字段均被拒绝", () => {
    const badStatus = InboundOrderResponseSchema.safeParse({ ...inboundPayload, status: "DONE" })
    expect(badStatus.success).toBe(false)

    const driftedItem = InboundOrderResponseSchema.safeParse({
      ...inboundPayload,
      items: [{ skuCode: "SKU-001", quantity: 1, note: "x" }],
    })
    expect(driftedItem.success).toBe(false)
  })

  it("OutboundOrderResponseSchema 解析真实形状（含 confirmedQuantity）", () => {
    expect(OutboundOrderResponseSchema.parse(outboundPayload)).toEqual(outboundPayload)
    const parsed = OutboundOrderResponseSchema.safeParse(outboundPayload)
    expect(parsed.success).toBe(true)
  })

  it("OutboundOrderResponseSchema：sourceType 枚举外的值被拒绝", () => {
    const parsed = OutboundOrderResponseSchema.safeParse({
      ...outboundPayload,
      sourceType: "MYSTERY",
    })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("sourceType")
    }
  })
})

describe("inventory 枚举契约（与 common.ts 定义对齐）", () => {
  it("WarehouseType / 库单状态枚举接受合法值、拒绝非法值", () => {
    expect(WarehouseTypeSchema.safeParse("OVERSEAS").success).toBe(true)
    expect(WarehouseTypeSchema.safeParse("SHARED").success).toBe(false)

    expect(InboundOrderStatusSchema.safeParse("CONFIRMED").success).toBe(true)
    expect(InboundOrderStatusSchema.safeParse("CANCELLED").success).toBe(false)

    expect(OutboundOrderStatusSchema.safeParse("CANCELLED").success).toBe(true)
    expect(OutboundOrderStatusSchema.safeParse("DRAFT").success).toBe(false)
  })

  it("InventoryTxType / InventoryQtyType 枚举接受合法值、拒绝非法值", () => {
    for (const tx of ["PURCHASE_INBOUND", "TRANSFER_IN_TRANSIT", "QUALITY_RELEASE"]) {
      expect(InventoryTxTypeSchema.safeParse(tx).success).toBe(true)
    }
    expect(InventoryTxTypeSchema.safeParse("TRANSFER").success).toBe(false)

    for (const qty of ["AVAILABLE", "LOCKED", "IN_TRANSIT", "UNAVAILABLE"]) {
      expect(InventoryQtyTypeSchema.safeParse(qty).success).toBe(true)
    }
    expect(InventoryQtyTypeSchema.safeParse("RESERVED").success).toBe(false)
  })
})

describe("inventory 店铺库存上报规则与仓库国家/区域 Schema", () => {
  it("WarehouseResponseSchema 兼容 countryCode 与 regionCode", () => {
    const parsed = WarehouseResponseSchema.parse({
      ...warehousePayload,
      countryCode: "US",
      regionCode: "NA",
    })
    expect(parsed.countryCode).toBe("US")
    expect(parsed.regionCode).toBe("NA")
  })

  it("ShopInventoryRuleResponseSchema 校验枚举与字段", () => {
    expect(LogicalStockModeSchema.options).toEqual(["DISABLED", "EXCLUSIVE", "SHARED_POOL"])
    expect(SellableStockSourceSchema.options).toEqual(["CENTRAL", "LOGICAL"])
    const rule = {
      id: 1,
      shopCode: "AMZ-US-01",
      logicalStockMode: "SHARED_POOL",
      shareRatio: 0.6,
      sellableSource: "LOGICAL",
      warehouseRegions: ["NA"],
      warehouseCodes: ["WH-US-1"],
      safetyStock: 5,
      reportEnabled: true,
      configured: true,
    }
    expect(ShopInventoryRuleResponseSchema.parse(rule)).toEqual(rule)
  })
})
