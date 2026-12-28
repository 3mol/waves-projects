import { z } from "zod"

export const DLT_OPS_SERVICES = [
  {
    code: "waves-order",
    label: "订单服务",
    topics: ["PlatformOrderReceived", "GoodsListingChanged"],
  },
  {
    code: "waves-goods",
    label: "商品服务",
    topics: ["PlatformProductSynced", "GoodsPublishCompleted"],
  },
  {
    code: "waves-inventory",
    label: "库存服务",
    topics: [
      "ShipmentCompleted",
      "InventoryAvailableChanged",
      "GoodsListingChanged",
      "TransferCompleted",
      "PurchaseCostAdjusted",
    ],
  },
  {
    code: "waves-settlement",
    label: "结算服务",
    topics: [
      "PurchaseInboundSettlementRequested",
      "PurchaseReturnSettlementRequested",
      "ShipmentFreightSettlementRequested",
      "SalesOrderReceivableRequested",
      "SettlementAdjustmentRequested",
    ],
  },
  {
    code: "waves-transfer",
    label: "调拨服务",
    topics: [
      "ShipmentCompleted",
      "TransferOrderConfirmed",
      "TransferFulfillmentCreated",
      "TransferFulfillmentMemberAdded",
      "TransferFulfillmentDispatched",
      "TransferFulfillmentPacked",
      "TransferFulfillmentTransported",
      "TransferFulfillmentDelivered",
      "TransferFulfillmentCancelled",
      "TransferOrderCancelled",
    ],
  },
  {
    code: "waves-order-sync",
    label: "订单同步服务",
    topics: [
      "SellableInventoryReportRequested",
      "SalesPackageHandedOver",
      "SalesOrderCancelled",
      "GoodsListingChanged",
      "SalesOrderSkuMissing",
      "GoodsPublishRequested",
      "ShopSecretConfigChanged",
    ],
  },
  {
    code: "waves-stats",
    label: "经营统计服务",
    topics: [
      "PlatformOrderReceived",
      "SalesOrderReceivableRequested",
      "InventoryCostChanged",
      "PurchaseInboundSettlementRequested",
      "PurchaseReturnSettlementRequested",
      "SettlementAdjustmentRequested",
      "ShipmentFreightSettlementRequested",
      "ShipmentCompleted",
      "TransferCompleted",
    ],
  },
] as const

export const OUTBOX_OPS_SERVICES = [
  {
    code: "waves-base",
    label: "基础数据服务",
    topics: ["ShopSecretConfigChanged"],
  },
  {
    code: "waves-goods",
    label: "商品服务",
    topics: ["GoodsListingChanged", "GoodsPublishRequested"],
  },
  {
    code: "waves-inventory",
    label: "库存服务",
    topics: [
      "InventoryAvailableChanged",
      "SellableInventoryReportRequested",
      "InventoryCostChanged",
    ],
  },
  {
    code: "waves-order",
    label: "订单服务",
    topics: [
      "SalesOrderReceivableRequested",
      "SalesOrderSkuMissing",
      "SalesPackageHandedOver",
      "SalesOrderCancelled",
    ],
  },
  {
    code: "waves-order-sync",
    label: "订单同步服务",
    topics: ["PlatformOrderReceived", "PlatformProductSynced", "GoodsPublishCompleted"],
  },
  {
    code: "waves-purchase",
    label: "采购服务",
    topics: [
      "PurchaseInboundSettlementRequested",
      "PurchaseReturnSettlementRequested",
      "PurchaseCostAdjusted",
      "SettlementAdjustmentRequested",
    ],
  },
  {
    code: "waves-logistics",
    label: "物流服务",
    topics: ["ShipmentCompleted", "ShipmentFreightSettlementRequested"],
  },
  {
    code: "waves-transfer",
    label: "调拨服务",
    topics: [
      "TransferOrderConfirmed",
      "TransferFulfillmentCreated",
      "TransferFulfillmentMemberAdded",
      "TransferFulfillmentDispatched",
      "TransferFulfillmentPacked",
      "TransferFulfillmentTransported",
      "TransferFulfillmentDelivered",
      "TransferFulfillmentCancelled",
      "TransferOrderCancelled",
      "TransferCompleted",
      "TransferPlanCancelled",
    ],
  },
] as const

export type DltServiceCode = (typeof DLT_OPS_SERVICES)[number]["code"]
export type OutboxServiceCode = (typeof OUTBOX_OPS_SERVICES)[number]["code"]

export const DltStatusSchema = z.enum(["OPEN", "REPLAYED", "IGNORED"])
export type DltStatus = z.infer<typeof DltStatusSchema>
export const DltStatusLabels: Record<DltStatus, string> = {
  OPEN: "待处理",
  REPLAYED: "已重放",
  IGNORED: "已忽略",
}

export const DeadLetterRecordSchema = z
  .object({
    id: z.number(),
    originalTopic: z.string(),
    originalPartition: z.number(),
    originalOffset: z.number(),
    dltTopic: z.string(),
    consumerGroup: z.string(),
    eventId: z.string().nullable(),
    eventKey: z.string().nullable(),
    eventType: z.string().nullable(),
    payloadJson: z.string(),
    traceparent: z.string().nullable(),
    exceptionClass: z.string().nullable(),
    exceptionMessage: z.string().nullable(),
    stacktrace: z.string().nullable(),
    status: DltStatusSchema,
    replayCount: z.number(),
    replayedAt: z.string().nullable(),
    resolutionNote: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type DeadLetterRecord = z.infer<typeof DeadLetterRecordSchema>

export const DltReplayFailureSchema = z
  .object({
    id: z.number(),
    reason: z.string(),
  })
  .strict()
export type DltReplayFailure = z.infer<typeof DltReplayFailureSchema>

export const DltReplayBatchResultSchema = z
  .object({
    requested: z.number(),
    succeeded: z.number(),
    failed: z.number(),
    failures: z.array(DltReplayFailureSchema),
  })
  .strict()
export type DltReplayBatchResult = z.infer<typeof DltReplayBatchResultSchema>

export const OutboxStatusSchema = z.enum(["PENDING", "SENT", "DEAD"])
export type OutboxStatus = z.infer<typeof OutboxStatusSchema>
export const OutboxStatusLabels: Record<OutboxStatus, string> = {
  PENDING: "待投递",
  SENT: "已发送",
  DEAD: "已死信",
}

export const OutboxRecordSchema = z
  .object({
    id: z.number(),
    eventId: z.string(),
    topic: z.string(),
    eventKey: z.string(),
    eventType: z.string(),
    payloadJson: z.string(),
    traceparent: z.string().nullable(),
    status: OutboxStatusSchema,
    retryCount: z.number(),
    nextRetryAt: z.string(),
    lastError: z.string().nullable(),
    createdAt: z.string(),
    sentAt: z.string().nullable(),
  })
  .strict()
export type OutboxRecord = z.infer<typeof OutboxRecordSchema>

const W3C_TRACEPARENT_RE = /^[0-9a-f]{2}-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$/i

export function extractTraceIdFromTraceparent(
  traceparent: string | null | undefined,
): string | null {
  if (!traceparent) return null
  const match = W3C_TRACEPARENT_RE.exec(traceparent.trim())
  return match ? match[1].toLowerCase() : null
}

export function formatPayloadJson(raw: string): { formatted: string; isJson: boolean } {
  const trimmed = raw.trim()
  if (!trimmed) {
    return { formatted: raw, isJson: false }
  }
  try {
    const parsed: unknown = JSON.parse(trimmed)
    return { formatted: JSON.stringify(parsed, null, 2), isJson: true }
  } catch {
    return { formatted: raw, isJson: false }
  }
}

export function shortExceptionClass(fqcn: string | null | undefined): string {
  if (!fqcn) return "—"
  const idx = fqcn.lastIndexOf(".")
  return idx >= 0 ? fqcn.slice(idx + 1) : fqcn
}
