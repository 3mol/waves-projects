import {
  InboundOrderStatusSchema,
  InventoryQtyTypeSchema,
  InventoryTxTypeSchema,
  OutboundOrderStatusSchema,
  WarehouseTypeSchema,
} from "@/lib/schemas/common"
import {
  CentralInventoryResponseSchema,
  ChannelRecalcTriggerReasonSchema,
  ChannelReconcileResponseSchema,
  CrossPoolOverlapWarningSchema,
  InboundOrderResponseSchema,
  InventoryResponseSchema,
  InventoryTransactionSchema,
  LogicalInventoryFlowResponseSchema,
  LogicalInventoryResponseSchema,
  LogicalStockModeSchema,
  OutboundOrderResponseSchema,
  SellableInventoryQueryResponseSchema,
  SellableStockSourceSchema,
  ShopInventoryRuleResponseSchema,
  ShopSkuInventoryRuleResponseSchema,
  WarehouseResponseSchema,
  detectSharedPoolRatioOverflow,
} from "@/lib/schemas/inventory"
import { describe, expect, it } from "vitest"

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

const inventoryPayload = {
  id: 2,
  warehouseCode: "WH-001",
  skuCode: "SKU-001",
  availableQty: 100,
  lockedQty: 10,
  inTransitQty: 5,
  unavailableQty: 0,
  totalQty: 115,
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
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
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
}

const outboundPayload = {
  id: 5,
  outboundOrderCode: "OUT-001",
  warehouseCode: "WH-001",
  sourceType: "SALES_ORDER",
  sourceCode: "SO-001",
  status: "CONFIRMED",
  items: [{ skuCode: "SKU-001", quantity: 5, confirmedQuantity: 4 }],
  createdAt: "2027-01-01T10:00:00",
  updatedAt: "2027-01-01T10:00:00",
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
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(ShopInventoryRuleResponseSchema.parse(rule)).toEqual(rule)
  })

  it("strictly validates channel inventory, SKU overrides, flows, sellable query, reconcile response, and pool ratio overflow", () => {
    expect(ChannelRecalcTriggerReasonSchema.options).toContain("MANUAL_RECONCILE")

    const skuRule = {
      id: 10,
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
    expect(ShopSkuInventoryRuleResponseSchema.parse(skuRule)).toEqual(skuRule)
    expect(ShopSkuInventoryRuleResponseSchema.safeParse({ ...skuRule, extra: 1 }).success).toBe(
      false,
    )

    const central = {
      skuCode: "SKU-1",
      scopeKey: "REGION:NA",
      centralAvailableQty: 100,
      totalLockedQty: 5,
      totalInTransitQty: 2,
      totalUnavailableQty: 1,
      warehouses: [
        {
          warehouseCode: "WH-US-1",
          warehouseName: "美西仓",
          regionCode: "NA",
          availableQty: 100,
          lockedQty: 5,
          inTransitQty: 2,
          unavailableQty: 1,
        },
      ],
    }
    expect(CentralInventoryResponseSchema.parse(central)).toEqual(central)

    const logical = {
      id: 1,
      shopCode: "SHOP-A",
      skuCode: "SKU-1",
      scopeKey: "GLOBAL",
      logicalMode: "SHARED_POOL",
      centralQty: 100,
      allocatedQty: 60,
      ratioNormalized: true,
      calcVersion: 2,
      updatedAt: "2026-12-08T10:00:00",
      createdAt: "2026-12-08T10:00:00",
    }
    expect(LogicalInventoryResponseSchema.parse(logical)).toEqual(logical)

    const flow = {
      id: 2,
      shopCode: "SHOP-A",
      skuCode: "SKU-1",
      scopeKey: "GLOBAL",
      logicalMode: "SHARED_POOL",
      qtyBefore: 0,
      qtyAfter: 60,
      delta: 60,
      centralQty: 100,
      triggerReason: "INVENTORY_CHANGED",
      referenceCode: "IB-1",
      createdAt: "2026-12-08T10:00:00",
    }
    expect(LogicalInventoryFlowResponseSchema.parse(flow)).toEqual(flow)

    const warning = {
      scopeKeyA: "GLOBAL",
      shopCodesA: ["SHOP-B"],
      scopeKeyB: "REGION:NA",
      shopCodesB: ["SHOP-A"],
      overlappingWarehouseCodes: ["WH-US-1"],
    }
    expect(CrossPoolOverlapWarningSchema.parse(warning)).toEqual(warning)

    const sellableQuery = {
      snapshots: {
        content: [
          {
            id: 3,
            shopCode: "SHOP-A",
            platformSku: "PSKU-1",
            skuCode: "SKU-1",
            salesPlatform: "AMAZON",
            sellableSource: "LOGICAL",
            scopeKey: "GLOBAL",
            baseQty: 60,
            safetyStock: 5,
            sellableQty: 55,
            lastDispatchedQty: 55,
            reportVersion: 1,
            lastCalculatedAt: "2026-12-08T10:00:00",
            lastDispatchedAt: "2026-12-08T10:00:01",
            updatedAt: "2026-12-08T10:00:01",
            createdAt: "2026-12-08T10:00:00",
          },
        ],
        total: 1,
        page: 0,
        size: 20,
      },
      crossPoolWarnings: [warning],
    }
    expect(SellableInventoryQueryResponseSchema.parse(sellableQuery)).toEqual(sellableQuery)

    const reconcileResp = {
      triggeredSkus: 2,
      recalculatedSkus: 2,
      dispatchedReports: 3,
      skippedReports: 1,
      failedSkus: [],
    }
    expect(ChannelReconcileResponseSchema.parse(reconcileResp)).toEqual(reconcileResp)

    const warnings = detectSharedPoolRatioOverflow([
      {
        id: 1,
        shopCode: "SHOP-A",
        logicalStockMode: "SHARED_POOL",
        shareRatio: 0.7,
        sellableSource: "LOGICAL",
        warehouseRegions: ["NA"],
        warehouseCodes: [],
        safetyStock: 0,
        reportEnabled: true,
        configured: true,
        createdAt: "2027-01-01T10:00:00",
        updatedAt: "2027-01-01T10:00:00",
      },
      {
        id: 2,
        shopCode: "SHOP-B",
        logicalStockMode: "SHARED_POOL",
        shareRatio: 0.5,
        sellableSource: "LOGICAL",
        warehouseRegions: ["NA"],
        warehouseCodes: [],
        safetyStock: 0,
        reportEnabled: true,
        configured: true,
        createdAt: "2027-01-01T10:00:00",
        updatedAt: "2027-01-01T10:00:00",
      },
      {
        id: 3,
        shopCode: "SHOP-C",
        logicalStockMode: "SHARED_POOL",
        shareRatio: 0.4,
        sellableSource: "LOGICAL",
        warehouseRegions: [],
        warehouseCodes: ["WH-1"],
        safetyStock: 0,
        reportEnabled: true,
        configured: true,
        createdAt: "2027-01-01T10:00:00",
        updatedAt: "2027-01-01T10:00:00",
      },
    ])
    expect(warnings).toEqual([
      {
        scopeKey: "REGION:NA",
        totalRatio: 1.2,
        shopCodes: ["SHOP-A", "SHOP-B"],
      },
    ])
  })
})
