import { AuditTimeCell, auditTimeColumn, computePaginationRange } from "@/features/common/b2"
import { resolveSourceDocType } from "@/features/common/doc-ref"
import { renderToStaticMarkup } from "react-dom/server"
import { describe, expect, it } from "vitest"

describe("computePaginationRange", () => {
  it("空数据时返回 0..0", () => {
    expect(computePaginationRange(0, 20, 0)).toEqual({ start: 0, end: 0 })
  })

  it("total=25, size=20 时第 1 页为 1..20，第 2 页为 21..25（修复旧倒推公式 bug）", () => {
    expect(computePaginationRange(0, 20, 25)).toEqual({ start: 1, end: 20 })
    expect(computePaginationRange(1, 20, 25)).toEqual({ start: 21, end: 25 })
  })

  it("整除页边界计算准确", () => {
    expect(computePaginationRange(0, 20, 40)).toEqual({ start: 1, end: 20 })
    expect(computePaginationRange(1, 20, 40)).toEqual({ start: 21, end: 40 })
  })
})

describe("resolveSourceDocType", () => {
  it("将已知来源类型映射为对应单据类型", () => {
    expect(resolveSourceDocType("PURCHASE_RECEIVE", "RO-1")).toBe("receive-order")
    expect(resolveSourceDocType("SALES_ORDER", "SO-1")).toBe("sales-order")
    expect(resolveSourceDocType("INBOUND_ORDER", "IB-1")).toBe("inbound-order")
    expect(resolveSourceDocType("OUTBOUND_ORDER", "OB-1")).toBe("outbound-order")
  })

  it("TRANSFER 按编码前缀识别调拨单/履约/运单", () => {
    expect(resolveSourceDocType("TRANSFER", "TO-001")).toBe("transfer-order")
    expect(resolveSourceDocType("TRANSFER", "TF-001")).toBe("transfer-fulfillment")
    expect(resolveSourceDocType("TRANSFER", "MPS-001")).toBe("multi-package-shipment")
    expect(resolveSourceDocType("TRANSFER", "OTHER")).toBeNull()
  })

  it("结算明细来源映射准确识别入库单、运单与多包裹货件", () => {
    expect(resolveSourceDocType("PURCHASE_INBOUND", "IB-RO-001")).toBe("inbound-order")
    expect(resolveSourceDocType("SHIPMENT_FREIGHT", "SHP-001")).toBe("shipment")
    expect(resolveSourceDocType("SHIPMENT_FREIGHT", "MPS-001")).toBe("multi-package-shipment")
  })

  it("手工或未知类型安全返回 null", () => {
    expect(resolveSourceDocType("MANUAL", "MAN-1")).toBeNull()
    expect(resolveSourceDocType("ADJUSTMENT", "ADJ-1")).toBeNull()
  })
})

describe("AuditTimeCell / auditTimeColumn", () => {
  it("在单列内同时展示创建时间与修改时间并带 title 提示", () => {
    const col = auditTimeColumn<{ createdAt: string; updatedAt: string }>()
    expect(col.key).toBe("auditTime")
    expect(col.header).toBe("时间")
    const html = renderToStaticMarkup(
      col.cell({ createdAt: "2027-01-01T10:00:00", updatedAt: "2027-01-02T12:30:00" }),
    )
    expect(html).toContain(">C<")
    expect(html).toContain(">U<")
    expect(html).toContain("创建时间：")
    expect(html).toContain("修改时间：")
    expect(html).toContain("2027/01/01")
    expect(html).toContain("2027/01/02")
  })

  it("缺失时间值时安全降级为 —", () => {
    const html = renderToStaticMarkup(AuditTimeCell({ createdAt: null, updatedAt: undefined }))
    expect(html).toContain("创建时间：—")
    expect(html).toContain("修改时间：—")
  })
})
