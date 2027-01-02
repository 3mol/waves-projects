import {
  PaymentResponseSchema,
  SettlementItemResponseSchema,
  SettlementOrderResponseSchema,
} from "@/lib/schemas/settlement"
import { describe, expect, it } from "vitest"

describe("settlement 域响应契约", () => {
  it("SettlementItemResponse 与 PaymentResponse 严格解析含可空字段", () => {
    const item = {
      id: 1,
      itemCode: "SI-001",
      direction: "PAYABLE",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
      sourceType: "PURCHASE_INBOUND",
      sourceCode: "IB-RO-001",
      amount: "1200.00",
      quantity: 10,
      unitPrice: "120.00",
      remark: null,
      settlementOrderCode: "SET-001",
      billedAt: "2026-11-22T10:00:00",
      createdAt: "2026-11-22T10:00:00",
      updatedAt: "2026-11-22T10:00:00",
    }
    expect(SettlementItemResponseSchema.parse(item)).toEqual(item)
    expect(SettlementItemResponseSchema.safeParse({ ...item, extra: 1 }).success).toBe(false)

    const payment = {
      id: 2,
      paymentCode: "PAY-001",
      settlementOrderCode: "SET-001",
      direction: "PAYMENT",
      amount: 500,
      paidAt: "2026-11-22T11:30:00",
      channel: "BANK_TRANSFER",
      voucherNo: "VCH-001",
      remark: "首付款",
      createdAt: "2026-11-22T11:30:05",
      updatedAt: "2026-11-22T11:30:05",
    }
    expect(PaymentResponseSchema.parse(payment)).toEqual(payment)
    expect(PaymentResponseSchema.safeParse({ ...payment, unknown: true }).success).toBe(false)
  })

  it("SettlementOrderResponse 严格解析含明细/付款与时间戳", () => {
    const order = {
      id: 3,
      settlementOrderCode: "SET-001",
      direction: "PAYABLE",
      counterpartyType: "SUPPLIER",
      counterpartyCode: "SUP-1",
      counterpartyName: "深圳供货商",
      periodStart: "2026-11-01",
      periodEnd: "2026-11-22",
      totalAmount: "1200.00",
      paidAmount: "500.00",
      status: "PARTIALLY_PAID",
      items: [],
      payments: [],
      remark: null,
      createdAt: "2026-11-22T09:00:00",
      confirmedAt: "2026-11-22T09:30:00",
      reconciledAt: "2026-11-22T10:00:00",
      closedAt: null,
      updatedAt: "2026-11-22T10:00:00",
    }
    expect(SettlementOrderResponseSchema.parse(order)).toEqual(order)
    expect(SettlementOrderResponseSchema.safeParse({ ...order, extraField: "x" }).success).toBe(
      false,
    )
  })
})
