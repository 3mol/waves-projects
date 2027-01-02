import {
  AddSkusToDraftPoolResponseSchema,
  ConfirmPurchaseDraftResponseSchema,
  CreatePurchaseOrdersFromSkusResponseSchema,
  PurchaseDraftConfirmPreviewResponseSchema,
  PurchaseDraftPoolResponseSchema,
  PurchaseDraftPoolStatsResponseSchema,
  PurchaseOrderResponseSchema,
  PurchaseReturnResponseSchema,
  PurchaseSummaryAnalysisSchema,
  ReceiveOrderResponseSchema,
  SkuPurchaseAnalysisListSchema,
  SkuQuoteBatchResponseSchema,
  SkuSupplierResponseSchema,
  SupplierPurchaseAnalysisListSchema,
  SupplierResponseSchema,
} from "@/lib/schemas/purchase"
import { describe, expect, it } from "vitest"

describe("purchase 域响应契约", () => {
  it("PurchaseOrderResponse 严格解析含 BigDecimal 与 receivedQuantity", () => {
    const payload = {
      id: 1,
      purchaseOrderCode: "PO-001",
      supplierCode: "SUP-001",
      status: "SHIPPED",
      totalAmount: "1200.50",
      items: [{ skuCode: "SKU-1", quantity: 10, unitPrice: 120.05, receivedQuantity: 4 }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(PurchaseOrderResponseSchema.parse(payload)).toEqual(payload)
    expect(PurchaseOrderResponseSchema.safeParse({ ...payload, extra: 1 }).success).toBe(false)
  })

  it("ReceiveOrderResponse 与 SupplierResponse 严格解析", () => {
    const ro = {
      id: 2,
      receiveOrderCode: "RO-001",
      supplierCode: "SUP-001",
      warehouseCode: "WH-1",
      status: "CONFIRMED",
      items: [{ purchaseOrderCode: "PO-001", skuCode: "SKU-1", quantity: 4 }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(ReceiveOrderResponseSchema.parse(ro)).toEqual(ro)
    expect(ReceiveOrderResponseSchema.safeParse({ ...ro, unknown: true }).success).toBe(false)

    const sup = {
      id: 3,
      code: "SUP-001",
      name: "深圳华强供货",
      contactName: "张工",
      contactPhone: "13800000000",
      address: "深圳市南山区",
      status: 1,
      sourcePlatform: "1688",
      externalMemberId: "b2b-123456",
      shopUrl: "https://m.1688.com/winport/b2b-123456.html",
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(SupplierResponseSchema.parse(sup)).toEqual(sup)
    expect(SupplierResponseSchema.safeParse({ ...sup, extraField: "x" }).success).toBe(false)
  })

  it("PurchaseReturnResponse 允许可空 purchaseOrderCode 且严格校验", () => {
    const unlinked = {
      id: 4,
      returnCode: "PR-001",
      supplierCode: "SUP-001",
      purchaseOrderCode: null,
      status: "RETURNED",
      items: [{ skuCode: "SKU-1", quantity: 2, unitPrice: "50.00" }],
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(PurchaseReturnResponseSchema.parse(unlinked)).toEqual(unlinked)
    expect(PurchaseReturnResponseSchema.safeParse({ ...unlinked, unexpected: 1 }).success).toBe(
      false,
    )
  })

  it("采购分析响应 schema 严格解析", () => {
    const summary = { totalAmount: "9800.00", totalPurchaseOrderCount: 5, activeSupplierCount: 2 }
    expect(PurchaseSummaryAnalysisSchema.parse(summary)).toEqual(summary)
    expect(PurchaseSummaryAnalysisSchema.safeParse({ ...summary, extra: 1 }).success).toBe(false)

    const bySupplier = [
      {
        supplierCode: "SUP-001",
        supplierName: "供应商A",
        purchaseOrderCount: 3,
        totalAmount: 5000,
        totalQuantity: 100,
      },
    ]
    expect(SupplierPurchaseAnalysisListSchema.parse(bySupplier)).toEqual(bySupplier)

    const bySku = [
      { skuCode: "SKU-1", purchaseQuantity: 50, totalAmount: "2500.00", avgUnitPrice: "50.00" },
    ]
    expect(SkuPurchaseAnalysisListSchema.parse(bySku)).toEqual(bySku)
  })

  it("SkuSupplier / 报价 / 自动生成采购单 schema 严格解析", () => {
    const binding = {
      id: 11,
      skuCode: "SKU-1",
      supplierCode: "SUP-1688-DEMO",
      supplierName: "义乌测试厂",
      sourcePlatform: "1688",
      sourceOfferId: "1016049101328",
      sourceSkuId: "s-1",
      sourceUrl: "https://detail.1688.com/offer/1016049101328.html",
      currencyCode: "CNY",
      unitPrice: "2.65",
      priceTiers: [{ minQuantity: 10, maxQuantity: 99, price: "2.20" }],
      minOrderQuantity: 10,
      leadTimeDays: 3,
      shippingFee: "5.00",
      isDefault: true,
      status: 1,
      remark: "",
      createdAt: "2027-01-01T10:00:00",
      updatedAt: "2027-01-01T10:00:00",
    }
    expect(SkuSupplierResponseSchema.parse(binding)).toEqual(binding)
    expect(SkuSupplierResponseSchema.safeParse({ ...binding, drift: true }).success).toBe(false)

    const quote = {
      items: [
        {
          skuCode: "SKU-1",
          quantity: 12,
          effectiveQuantity: 12,
          matched: true,
          supplierCode: "SUP-1688-DEMO",
          supplierName: "义乌测试厂",
          sourcePlatform: "1688",
          sourceUrl: "https://detail.1688.com/offer/1016049101328.html",
          currencyCode: "CNY",
          baseUnitPrice: "2.65",
          resolvedUnitPrice: "2.20",
          matchedTier: { minQuantity: 10, maxQuantity: 99, price: "2.20" },
          minOrderQuantity: 10,
          belowMoq: false,
          isDefault: true,
          shippingFee: "5.00",
        },
      ],
      unboundSkuCodes: [],
    }
    expect(SkuQuoteBatchResponseSchema.parse(quote)).toEqual(quote)

    const autoPo = { orders: [], skippedSkuCodes: ["SKU-UNBOUND"] }
    expect(CreatePurchaseOrdersFromSkusResponseSchema.parse(autoPo)).toEqual(autoPo)
  })

  it("采购草稿池与全仓可用库存预览 schema 严格解析", () => {
    const draft = {
      id: 21,
      draftCode: "PDP-20270102230000-AB12",
      supplierCode: "SUP-A",
      supplierName: "供应商A",
      currencyCode: "CNY",
      status: "OPEN",
      convertedPurchaseOrderCode: null,
      convertedAt: null,
      remark: "",
      totalPlannedQuantity: 12,
      estimatedTotalAmount: "96.00",
      items: [
        {
          skuCode: "SKU01",
          demandQuantity: 12,
          plannedQuantity: 12,
          unitPrice: "8.00",
          minOrderQuantity: 2,
          sourceUrl: "https://detail.1688.com/offer/1001.html",
          lineTotal: "96.00",
        },
      ],
      sources: [
        {
          sourceType: "SALES_ORDER",
          sourceCode: "SO-1001",
          skuCode: "SKU01",
          quantity: 6,
          status: "ACTIVE",
          createdAt: "2027-01-02T22:00:00",
        },
      ],
      createdAt: "2027-01-02T22:00:00",
      updatedAt: "2027-01-02T22:30:00",
    }
    expect(PurchaseDraftPoolResponseSchema.parse(draft)).toEqual(draft)
    expect(PurchaseDraftPoolResponseSchema.safeParse({ ...draft, unknown: true }).success).toBe(
      false,
    )

    const stats = { total: 3, byStatus: { OPEN: 2, CONVERTED: 1 }, stockWarnThreshold: 10 }
    expect(PurchaseDraftPoolStatsResponseSchema.parse(stats)).toEqual(stats)

    const added = {
      drafts: [
        {
          draftCode: "PDP-20270102230000-AB12",
          supplierCode: "SUP-A",
          supplierName: "供应商A",
          currencyCode: "CNY",
          action: "MERGED",
          affectedSkuCodes: ["SKU01"],
        },
      ],
      skippedSkuCodes: [],
      duplicateSkippedSkuCodes: [],
    }
    expect(AddSkusToDraftPoolResponseSchema.parse(added)).toEqual(added)

    const preview = {
      draftCode: "PDP-20270102230000-AB12",
      supplierCode: "SUP-A",
      supplierName: "供应商A",
      currencyCode: "CNY",
      status: "OPEN",
      respectMoq: true,
      stockWarnThreshold: 10,
      hasHighStockWarning: true,
      highStockSkuCodes: ["SKU01"],
      estimatedTotalAmount: "96.00",
      items: [
        {
          skuCode: "SKU01",
          demandQuantity: 12,
          plannedQuantity: 12,
          effectiveQuantity: 12,
          minOrderQuantity: 2,
          belowMoq: false,
          unitPrice: "8.00",
          matchedTier: { minQuantity: 10, maxQuantity: null, price: "8.00" },
          lineTotal: "96.00",
          sourceUrl: "https://detail.1688.com/offer/1001.html",
          totalAvailableQty: 15,
          totalInTransitQty: 4,
          highStockWarning: true,
          warehouses: [
            {
              warehouseCode: "WH-CN",
              warehouseName: "东莞中心仓",
              availableQty: 15,
              lockedQty: 1,
              inTransitQty: 4,
              totalQty: 20,
            },
          ],
        },
      ],
    }
    expect(PurchaseDraftConfirmPreviewResponseSchema.parse(preview)).toEqual(preview)
    expect(
      ConfirmPurchaseDraftResponseSchema.parse({ draft, purchaseOrder: null }).draft.draftCode,
    ).toBe("PDP-20270102230000-AB12")
  })
})
