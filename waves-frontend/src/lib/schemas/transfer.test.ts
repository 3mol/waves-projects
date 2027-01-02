import {
  AllocationResponseSchema,
  BoxResponseSchema,
  DispatchResponseSchema,
  FulfillmentMemberResponseSchema,
  FulfillmentResponseSchema,
  InboundLinkResponseSchema,
  QuotaRemainingResponseSchema,
  TransferFlowResponseSchema,
  TransferOrderResponseSchema,
  TransferOrderStatsSchema,
  TransferPlanResponseSchema,
} from "@/lib/schemas/transfer"
import { describe, expect, it } from "vitest"

const boxPayload = {
  id: 1,
  boxCode: "BOX-001",
  transferOrderCode: "TO-001",
  status: "DISPATCHED",
  shipmentCode: "SH-001",
  inboundOrderCode: null,
  items: [{ skuCode: "SKU-001", quantity: 10 }],
  weight: 12.5,
  dispatchedAt: "2026-01-02T00:00:00",
  deliveredAt: null,
}

const transferOrderPayload = {
  id: 2,
  transferOrderCode: "TO-001",
  transferPlanCode: "TP-001",
  fromWarehouseCode: "WH-001",
  toWarehouseCode: "WH-002",
  status: "IN_TRANSIT",
  fulfillmentCode: "TF-001",
  outboundOrderCode: "OUT-001",
  remark: "补货调拨",
  labels: ["PARTIAL_CANCELLED"],
  items: [
    {
      skuCode: "SKU-001",
      quantity: 100,
      dispatchedQuantity: 80,
      deliveredQuantity: 0,
      cancelledQuantity: 20,
    },
  ],
  boxes: [boxPayload],
  confirmedAt: "2026-01-01T00:00:00",
  completedAt: null,
  cancelledAt: null,
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-02T00:00:00",
}

const transferPlanPayload = {
  transferPlanCode: "TP-001",
  status: "PERFORMING",
  remark: null,
  batches: [
    {
      batchCode: "QB-001",
      importTaskCode: "T-001",
      lines: [{ toWarehouseCode: "WH-002", skuCode: "SKU-001", quantity: 100 }],
    },
  ],
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-02T00:00:00",
}

const fulfillmentPayload = {
  fulfillmentCode: "TF-001",
  status: "IN_TRANSIT",
  toWarehouseCode: "WH-002",
  channelCode: "CH-EXPRESS",
  memberOrderCodes: ["TO-001"],
  remark: null,
  boxes: [boxPayload],
  inboundLinks: [{ shipmentCode: "SH-001", inboundOrderCode: "IN-001", confirmed: false }],
  allocations: [
    { shipmentCode: "SH-001", transferOrderCode: "TO-001", skuCode: "SKU-001", quantity: 80 },
  ],
  createdAt: "2026-01-01T00:00:00",
  updatedAt: "2026-01-02T00:00:00",
}

describe("transfer 域响应契约（调拨单）", () => {
  it("TransferOrderResponseSchema 解析真实形状（含 items / boxes / 可空字段）", () => {
    expect(TransferOrderResponseSchema.parse(transferOrderPayload)).toEqual(transferOrderPayload)
  })

  it("TransferOrderResponseSchema：status 枚举外的值被拒绝", () => {
    const parsed = TransferOrderResponseSchema.safeParse({
      ...transferOrderPayload,
      status: "DONE",
    })
    expect(parsed.success).toBe(false)
    if (!parsed.success) {
      expect(parsed.error.issues[0]?.path).toContain("status")
    }
  })

  it("TransferOrderResponseSchema：items 内数量字段类型漂移被拒绝（嵌套 strict）", () => {
    const parsed = TransferOrderResponseSchema.safeParse({
      ...transferOrderPayload,
      items: [{ ...transferOrderPayload.items[0], dispatchedQuantity: "80" }],
    })
    expect(parsed.success).toBe(false)
  })

  it("TransferOrderResponseSchema.strict()：顶层多余字段拒收", () => {
    expect(
      TransferOrderResponseSchema.safeParse({ ...transferOrderPayload, extra: 1 }).success,
    ).toBe(false)
  })

  it("BoxResponseSchema：box 状态枚举外的值被拒绝", () => {
    const parsed = BoxResponseSchema.safeParse({ ...boxPayload, status: "LOST" })
    expect(parsed.success).toBe(false)
  })

  it("TransferOrderStatsSchema：KPI 统计含 byStatus / extra 双字典", () => {
    const stats = { total: 5, byStatus: { DRAFT: 2, IN_TRANSIT: 3 }, extra: {} }
    expect(TransferOrderStatsSchema.parse(stats)).toEqual(stats)
    expect(TransferOrderStatsSchema.safeParse({ total: 5, byStatus: { DRAFT: "2" } }).success).toBe(
      false,
    )
    expect(TransferOrderStatsSchema.safeParse({ ...stats, extra: 1 }).success).toBe(false)
  })

  it("TransferFlowResponseSchema：数量流水严格解析", () => {
    const flow = {
      skuCode: "SKU-001",
      kind: "DISPATCHED",
      qty: 80,
      sourceRef: "SH-001",
      operatorId: "U-001",
      createdAt: "2026-01-02T00:00:00",
    }
    expect(TransferFlowResponseSchema.parse(flow)).toEqual(flow)
    expect(TransferFlowResponseSchema.safeParse({ ...flow, qty: "80" }).success).toBe(false)
  })
})

describe("transfer 域响应契约（调拨计划 / 余量）", () => {
  it("TransferPlanResponseSchema 解析真实形状（嵌套额度批次）", () => {
    expect(TransferPlanResponseSchema.parse(transferPlanPayload)).toEqual(transferPlanPayload)
  })

  it("TransferPlanResponseSchema：批次行数量类型漂移被拒绝", () => {
    const parsed = TransferPlanResponseSchema.safeParse({
      ...transferPlanPayload,
      batches: [
        {
          ...transferPlanPayload.batches[0],
          lines: [{ toWarehouseCode: "WH-002", skuCode: "SKU-001", quantity: "100" }],
        },
      ],
    })
    expect(parsed.success).toBe(false)
  })

  it("QuotaRemainingResponseSchema：余量严格解析且多余字段拒收", () => {
    const remaining = { toWarehouseCode: "WH-002", skuCode: "SKU-001", remaining: 20 }
    expect(QuotaRemainingResponseSchema.parse(remaining)).toEqual(remaining)
    expect(QuotaRemainingResponseSchema.safeParse({ ...remaining, extra: 0 }).success).toBe(false)
  })
})

describe("transfer 域响应契约（调拨履约）", () => {
  it("FulfillmentResponseSchema 解析真实形状（boxes / inboundLinks / allocations）", () => {
    expect(FulfillmentResponseSchema.parse(fulfillmentPayload)).toEqual(fulfillmentPayload)
  })

  it("FulfillmentResponseSchema：inboundLinks.confirmed 类型漂移被拒绝", () => {
    const parsed = FulfillmentResponseSchema.safeParse({
      ...fulfillmentPayload,
      inboundLinks: [{ shipmentCode: "SH-001", inboundOrderCode: "IN-001", confirmed: "yes" }],
    })
    expect(parsed.success).toBe(false)
  })

  it("FulfillmentMemberResponseSchema：成员对账视图可空字段与 joined 标记", () => {
    const member = {
      transferOrderCode: "TO-002",
      status: null,
      fulfillmentCode: null,
      joined: false,
    }
    expect(FulfillmentMemberResponseSchema.parse(member)).toEqual(member)
    expect(FulfillmentMemberResponseSchema.safeParse({ ...member, joined: "false" }).success).toBe(
      false,
    )
  })

  it("InboundLinkResponseSchema / AllocationResponseSchema 严格解析", () => {
    const link = { shipmentCode: "SH-001", inboundOrderCode: "IN-001", confirmed: true }
    expect(InboundLinkResponseSchema.parse(link)).toEqual(link)
    expect(InboundLinkResponseSchema.safeParse({ ...link, extra: 1 }).success).toBe(false)

    const allocation = {
      shipmentCode: "SH-001",
      transferOrderCode: "TO-001",
      skuCode: "SKU-001",
      quantity: 80,
    }
    expect(AllocationResponseSchema.parse(allocation)).toEqual(allocation)
    expect(AllocationResponseSchema.safeParse({ ...allocation, extra: 1 }).success).toBe(false)
  })

  it("DispatchResponseSchema：交运结果返回 shipmentCode + trackingNo", () => {
    const dispatch = { shipmentCode: "SH-001", trackingNo: "TRK-9" }
    expect(DispatchResponseSchema.parse(dispatch)).toEqual(dispatch)
    const { trackingNo: _trackingNo, ...missing } = dispatch
    expect(DispatchResponseSchema.safeParse(missing).success).toBe(false)
  })
})
