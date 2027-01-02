import {
  PurchaseOrderResponseSchema,
  PurchaseReturnResponseSchema,
  PurchaseSummaryAnalysisSchema,
  ReceiveOrderResponseSchema,
  SkuPurchaseAnalysisListSchema,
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
})
