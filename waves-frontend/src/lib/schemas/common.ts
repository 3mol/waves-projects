import { z } from "zod"

/**
 * 契约说明：各域主实体的 Response schema 均为 `.strict()`——后端新增字段会立刻
 * 在前端报「响应结构不匹配契约」而非被静默丢弃；确需允许演进的 schema 应显式
 * 加注释说明。ResponseDto / pageSchema 这类包装 schema 保持默认 strip（不 strict）。
 *
 * data 可为 null：后端 `ResponseDto.error(code, message)` 的 data 恒为 null，
 * 允许 null 才能让业务错误码（如 1001）走 ApiError(code, message) 分支，
 * 而不是被误报成「响应结构不匹配契约」。
 */
export const ResponseDto = <T extends z.ZodTypeAny>(schema: T) =>
  z.object({
    code: z.number(),
    message: z.string(),
    data: schema.nullable(),
  })

export function pageSchema<T extends z.ZodTypeAny>(itemSchema: T) {
  return z.object({
    content: z.array(itemSchema),
    total: z.number(),
    page: z.number(),
    size: z.number(),
  })
}

export type Page<T> = {
  content: T[]
  total: number
  page: number
  size: number
}

export const PAGE_SIZE_OPTIONS = [10, 20, 50, 100] as const

/** 各单据域 KPI 统计统一契约（对应后端 StatusStatsResponse）。 */
export const StatusStatsSchema = z
  .object({
    total: z.number(),
    byStatus: z.record(z.string(), z.number()),
    extra: z.record(z.string(), z.number()),
  })
  .strict()
export type StatusStats = z.infer<typeof StatusStatsSchema>

export const SalesStatusSchema = z.enum(["DRAFT", "ON_SALE", "OFF_SALE", "SUSPENDED"])
export type SalesStatus = z.infer<typeof SalesStatusSchema>

export const SalesStatusLabels: Record<SalesStatus, string> = {
  DRAFT: "草稿",
  ON_SALE: "在售",
  OFF_SALE: "下架",
  SUSPENDED: "暂停",
}

export const WarehouseTypeSchema = z.enum(["SELF_OWNED", "THIRD_PARTY", "OVERSEAS", "RETURN"])
export const WarehouseTypeLabels: Record<string, string> = {
  SELF_OWNED: "自有仓",
  THIRD_PARTY: "第三方仓",
  OVERSEAS: "海外仓",
  RETURN: "退货仓",
}

export const PurchaseOrderStatusSchema = z.enum([
  "DRAFT",
  "SUBMITTED",
  "CONFIRMED",
  "SHIPPED",
  "PARTIAL_RECEIVED",
  "FULLY_RECEIVED",
  "CLOSED",
  "CANCELLED",
])
export const PurchaseOrderStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  SUBMITTED: "已提交",
  CONFIRMED: "已确认",
  SHIPPED: "已发运",
  PARTIAL_RECEIVED: "部分收货",
  FULLY_RECEIVED: "全部收货",
  CLOSED: "已关闭",
  CANCELLED: "已取消",
}

export const SalesOrderStatusSchema = z.enum([
  "PENDING",
  "ABNORMAL",
  "CONFIRMED",
  "FULFILLING",
  "SHIPPED",
  "COMPLETED",
  "CANCELLED",
])
export const SalesOrderStatusLabels: Record<string, string> = {
  PENDING: "待确认",
  ABNORMAL: "异常待处理",
  CONFIRMED: "已确认",
  FULFILLING: "履约中",
  SHIPPED: "已发货",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
}

export const SalesPlatformSchema = z.enum(["AMAZON", "SHOPIFY", "EBAY", "WALMART", "INDEPENDENT"])
export const SalesPlatformLabels: Record<string, string> = {
  AMAZON: "Amazon",
  SHOPIFY: "Shopify",
  EBAY: "eBay",
  WALMART: "Walmart",
  INDEPENDENT: "独立站",
}

export const SettlementOrderStatusSchema = z.enum([
  "DRAFT",
  "CONFIRMED",
  "RECONCILED",
  "PARTIALLY_PAID",
  "PAID",
  "CLOSED",
  "CANCELLED",
])
export const SettlementOrderStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  CONFIRMED: "已确认",
  RECONCILED: "已对账",
  PARTIALLY_PAID: "部分支付",
  PAID: "已支付",
  CLOSED: "已关闭",
  CANCELLED: "已取消",
}

export const SettlementDirectionSchema = z.enum(["PAYABLE", "RECEIVABLE"])
export const SettlementDirectionLabels: Record<string, string> = {
  PAYABLE: "应付",
  RECEIVABLE: "应收",
}

export const CounterpartyTypeSchema = z.enum(["SUPPLIER", "LOGISTICS", "CUSTOMER", "PLATFORM"])
export const CounterpartyTypeLabels: Record<string, string> = {
  SUPPLIER: "供应商",
  LOGISTICS: "物流",
  CUSTOMER: "客户",
  PLATFORM: "平台",
}

export const SettlementSourceTypeSchema = z.enum([
  "PURCHASE_INBOUND",
  "PURCHASE_RETURN",
  "SHIPMENT_FREIGHT",
  "SALES_ORDER",
  "PURCHASE_EXTRA_COST",
  "PURCHASE_PRICE_ADJUSTMENT",
  "TRANSFER_FREIGHT",
  "MANUAL_ADJUSTMENT",
])
export const SettlementSourceTypeLabels: Record<string, string> = {
  PURCHASE_INBOUND: "采购入库",
  PURCHASE_RETURN: "采购退货",
  SHIPMENT_FREIGHT: "运费",
  SALES_ORDER: "销售订单",
  PURCHASE_EXTRA_COST: "采购附加费",
  PURCHASE_PRICE_ADJUSTMENT: "采购价差调账",
  TRANSFER_FREIGHT: "调拨头程运费",
  MANUAL_ADJUSTMENT: "人工调账",
}

export const PaymentChannelSchema = z.enum(["BANK_TRANSFER", "ALIPAY", "WECHAT", "OFFSET", "OTHER"])
export const PaymentChannelLabels: Record<string, string> = {
  BANK_TRANSFER: "银行转账",
  ALIPAY: "支付宝",
  WECHAT: "微信",
  OFFSET: "冲抵",
  OTHER: "其他",
}

export const PaymentDirectionSchema = z.enum(["PAYMENT", "RECEIPT"])
export const PaymentDirectionLabels: Record<string, string> = {
  PAYMENT: "支付",
  RECEIPT: "收款",
}

export const ShipmentStatusSchema = z.enum([
  "CREATED",
  "LABEL_PRINTED",
  "PICKED_UP",
  "IN_TRANSIT",
  "CUSTOMS_CLEARED",
  "OUT_FOR_DELIVERY",
  "DELIVERED",
  "COMPLETED",
  "EXCEPTION",
])
export const ShipmentStatusLabels: Record<string, string> = {
  CREATED: "已创建",
  LABEL_PRINTED: "已打印面单",
  PICKED_UP: "已揽收",
  IN_TRANSIT: "运输中",
  CUSTOMS_CLEARED: "清关完成",
  OUT_FOR_DELIVERY: "派送中",
  DELIVERED: "已签收",
  COMPLETED: "已完成",
  EXCEPTION: "异常",
}

export const TransferStatusSchema = z.enum([
  "DRAFT",
  "CONFIRMED",
  "WAREHOUSE_PROCESSING",
  "WAIT_TRANSPORT",
  "DISPATCHING",
  "IN_TRANSIT",
  "COMPLETED",
  "CANCELLED",
])
export const TransferStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  CONFIRMED: "已确认",
  WAREHOUSE_PROCESSING: "仓库处理中",
  WAIT_TRANSPORT: "待运输",
  DISPATCHING: "交运中",
  IN_TRANSIT: "运输中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
}

export const TransferPlanStatusSchema = z.enum([
  "DRAFT",
  "SUBMITTED",
  "PERFORMING",
  "FINISHED",
  "CANCELLED",
])
export const TransferPlanStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  SUBMITTED: "已提交",
  PERFORMING: "执行中",
  FINISHED: "已完结",
  CANCELLED: "已取消",
}

export const TransferFulfillmentStatusSchema = z.enum([
  "PENDING",
  "WAREHOUSE_PROCESSING",
  "WAIT_TRANSPORT",
  "DISPATCHING",
  "IN_TRANSIT",
  "COMPLETED",
  "CANCELLED",
])
export const TransferFulfillmentStatusLabels: Record<string, string> = {
  PENDING: "待下发",
  WAREHOUSE_PROCESSING: "仓库处理中",
  WAIT_TRANSPORT: "待运输",
  DISPATCHING: "交运中",
  IN_TRANSIT: "运输中",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
}

/** 调拨单第二状态轴（labels），不改主状态。 */
export const ProcessLabelSchema = z.enum(["PARTIAL_CANCELLED"])
export const ProcessLabelLabels: Record<string, string> = {
  PARTIAL_CANCELLED: "部分取消",
}

/** 调拨单数量流水 kind。 */
export const TransferFlowKindSchema = z.enum(["PLANNED", "DISPATCHED", "DELIVERED", "CANCELLED"])
export const TransferFlowKindLabels: Record<string, string> = {
  PLANNED: "计划",
  DISPATCHED: "交运",
  DELIVERED: "签收",
  CANCELLED: "取消",
}

export const BoxStatusSchema = z.enum(["CREATED", "DISPATCHED", "DELIVERED"])
export const BoxStatusLabels: Record<string, string> = {
  CREATED: "已创建",
  DISPATCHED: "已交运",
  DELIVERED: "已签收",
}

export const InboundOrderStatusSchema = z.enum(["PROCESSING", "CONFIRMED"])
export const InboundOrderStatusLabels: Record<string, string> = {
  PROCESSING: "进行中",
  CONFIRMED: "已确认",
}

export const OutboundOrderStatusSchema = z.enum(["PROCESSING", "CONFIRMED", "CANCELLED"])
export const OutboundOrderStatusLabels: Record<string, string> = {
  PROCESSING: "进行中",
  CONFIRMED: "已确认",
  CANCELLED: "已取消",
}

export const InboundSourceTypeSchema = z.enum([
  "PURCHASE_RECEIVE",
  "RETURN_RECEIVE",
  "TRANSFER",
  "MANUAL",
])
export const InboundSourceTypeLabels: Record<string, string> = {
  PURCHASE_RECEIVE: "采购收货",
  RETURN_RECEIVE: "退货收货",
  TRANSFER: "调拨",
  MANUAL: "手工",
}

export const OutboundSourceTypeSchema = z.enum([
  "SALES_ORDER",
  "PURCHASE_RETURN",
  "TRANSFER",
  "MANUAL",
])
export const OutboundSourceTypeLabels: Record<string, string> = {
  SALES_ORDER: "销售订单",
  PURCHASE_RETURN: "采购退货",
  TRANSFER: "调拨",
  MANUAL: "手工",
}

export const InventoryTxTypeSchema = z.enum([
  "PURCHASE_INBOUND",
  "ORDER_LOCK",
  "ORDER_UNLOCK",
  "ORDER_OUTBOUND",
  "RETURN_INBOUND",
  "TRANSFER_IN",
  "TRANSFER_OUT",
  "TRANSFER_IN_TRANSIT",
  "ADJUSTMENT",
  "QUALITY_HOLD",
  "QUALITY_RELEASE",
  "PURCHASE_RETURN_OUT",
])
export const InventoryTxTypeLabels: Record<string, string> = {
  PURCHASE_INBOUND: "采购入库",
  ORDER_LOCK: "订单锁定",
  ORDER_UNLOCK: "订单解锁",
  ORDER_OUTBOUND: "订单出库",
  RETURN_INBOUND: "退货入库",
  TRANSFER_IN: "调拨入库",
  TRANSFER_OUT: "调拨出库",
  TRANSFER_IN_TRANSIT: "调拨在途",
  ADJUSTMENT: "调整",
  QUALITY_HOLD: "质检冻结",
  QUALITY_RELEASE: "质检释放",
  PURCHASE_RETURN_OUT: "采购退货出库",
}

export const InventoryQtyTypeSchema = z.enum(["AVAILABLE", "LOCKED", "IN_TRANSIT", "UNAVAILABLE"])
export const InventoryQtyTypeLabels: Record<string, string> = {
  AVAILABLE: "可用",
  LOCKED: "锁定",
  IN_TRANSIT: "在途",
  UNAVAILABLE: "不可用",
}

export const ReceiveOrderStatusSchema = z.enum(["DRAFT", "CONFIRMED"])
export const ReceiveOrderStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  CONFIRMED: "已确认",
}

export const PurchaseReturnStatusSchema = z.enum(["DRAFT", "SUBMITTED", "RETURNED"])
export const PurchaseReturnStatusLabels: Record<string, string> = {
  DRAFT: "草稿",
  SUBMITTED: "已提交",
  RETURNED: "已退货",
}

export const FulfillmentStatusSchema = z.enum([
  "PENDING",
  "PICKING",
  "PACKED",
  "SHIPPED",
  "CANCELLED",
])
export const FulfillmentStatusLabels: Record<string, string> = {
  PENDING: "待处理",
  PICKING: "拣货中",
  PACKED: "已打包",
  SHIPPED: "已发货",
  CANCELLED: "已取消",
}

export const PackageStatusSchema = z.enum(["CREATED", "PACKED", "HANDED_OVER", "CANCELLED"])
export const PackageStatusLabels: Record<string, string> = {
  CREATED: "已创建",
  PACKED: "已打包",
  HANDED_OVER: "已交接",
  CANCELLED: "已取消",
}

export const ChannelTypeSchema = z.enum([
  "INTERNATIONAL_EXPRESS",
  "INTERNATIONAL_PARCEL",
  "FBA_FIRST_LEG",
  "OVERSEAS_WAREHOUSE",
  "DOMESTIC_EXPRESS",
])
export const ChannelTypeLabels: Record<string, string> = {
  INTERNATIONAL_EXPRESS: "国际快递",
  INTERNATIONAL_PARCEL: "国际小包",
  FBA_FIRST_LEG: "FBA 头程",
  OVERSEAS_WAREHOUSE: "海外仓",
  DOMESTIC_EXPRESS: "国内快递",
}

export const SkuTypeSchema = z.enum(["SINGLE", "BUNDLE"])
export type SkuType = z.infer<typeof SkuTypeSchema>
export const SkuTypeLabels: Record<SkuType, string> = {
  SINGLE: "单品",
  BUNDLE: "组合品",
}

export const AttributeValueTypeSchema = z.enum(["TEXT", "NUMBER", "ENUM"])
export type AttributeValueType = z.infer<typeof AttributeValueTypeSchema>
export const AttributeValueTypeLabels: Record<AttributeValueType, string> = {
  TEXT: "文本",
  NUMBER: "数值",
  ENUM: "枚举",
}
