import { z } from "zod"
import {
  CounterpartyTypeSchema,
  PaymentChannelSchema,
  PaymentDirectionSchema,
  SettlementDirectionSchema,
  SettlementOrderStatusSchema,
  SettlementSourceTypeSchema,
  pageSchema,
} from "./common"

const BigDecimal = z.union([z.number(), z.string()])

type SettlementDirection = z.infer<typeof SettlementDirectionSchema>
type CounterpartyType = z.infer<typeof CounterpartyTypeSchema>
type SettlementSourceType = z.infer<typeof SettlementSourceTypeSchema>
type PaymentDirection = z.infer<typeof PaymentDirectionSchema>
type PaymentChannel = z.infer<typeof PaymentChannelSchema>

export const SettlementItemResponseSchema = z
  .object({
    id: z.number().nullable(),
    itemCode: z.string(),
    direction: SettlementDirectionSchema,
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    sourceType: SettlementSourceTypeSchema,
    sourceCode: z.string(),
    amount: BigDecimal,
    quantity: BigDecimal.nullable(),
    unitPrice: BigDecimal.nullable(),
    remark: z.string().nullable(),
    settlementOrderCode: z.string().nullable(),
    billedAt: z.string(),
    currencyCode: z.string().optional(),
    exchangeRate: BigDecimal.optional(),
    amountBase: BigDecimal.optional(),
    taxAmount: BigDecimal.optional(),
    skuCode: z.string().nullable().optional(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SettlementItem = z.infer<typeof SettlementItemResponseSchema>

export const PaymentResponseSchema = z
  .object({
    id: z.number().nullable(),
    paymentCode: z.string(),
    settlementOrderCode: z.string(),
    direction: PaymentDirectionSchema,
    amount: BigDecimal,
    paidAt: z.string(),
    channel: PaymentChannelSchema,
    voucherNo: z.string().nullable(),
    remark: z.string().nullable(),
    createdAt: z.string(),
    currencyCode: z.string().optional(),
    exchangeRate: BigDecimal.optional(),
    amountBase: BigDecimal.optional(),
    fxGainLossBase: BigDecimal.optional(),
    updatedAt: z.string(),
  })
  .strict()
export type Payment = z.infer<typeof PaymentResponseSchema>

export const SettlementOrderResponseSchema = z
  .object({
    id: z.number().nullable(),
    settlementOrderCode: z.string(),
    direction: SettlementDirectionSchema,
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    counterpartyName: z.string(),
    periodStart: z.string(),
    periodEnd: z.string(),
    totalAmount: BigDecimal,
    paidAmount: BigDecimal,
    status: SettlementOrderStatusSchema,
    items: z.array(SettlementItemResponseSchema),
    payments: z.array(PaymentResponseSchema),
    remark: z.string().nullable(),
    createdAt: z.string(),
    confirmedAt: z.string().nullable(),
    reconciledAt: z.string().nullable(),
    closedAt: z.string().nullable(),
    currencyCode: z.string().optional(),
    exchangeRate: BigDecimal.optional(),
    totalAmountBase: BigDecimal.optional(),
    paidAmountBase: BigDecimal.optional(),
    fxGainLossBase: BigDecimal.optional(),
    dueDate: z.string().nullable().optional(),
    creditTermCode: z.string().nullable().optional(),
    updatedAt: z.string(),
  })
  .strict()
export type SettlementOrderResponse = z.infer<typeof SettlementOrderResponseSchema>

export const SettlementOrderListSchema = z.array(SettlementOrderResponseSchema)
export const SettlementOrderPageSchema = pageSchema(SettlementOrderResponseSchema)

export const SettlementItemPageSchema = pageSchema(SettlementItemResponseSchema)
export const PaymentPageSchema = pageSchema(PaymentResponseSchema)

export interface CreateSettlementOrderRequest {
  settlementOrderCode: string
  direction: SettlementDirection
  counterpartyType: CounterpartyType
  counterpartyCode: string
  counterpartyName: string
  periodStart: string
  periodEnd: string
  remark?: string | null
  currencyCode?: string
  itemCodes?: string[] | null
}

export interface CreateSettlementItemRequest {
  itemCode: string
  direction: SettlementDirection
  counterpartyType: CounterpartyType
  counterpartyCode: string
  sourceType: SettlementSourceType
  sourceCode: string
  amount: number
  quantity?: number | null
  unitPrice?: number | null
  remark?: string | null
}

export interface CreatePaymentRequest {
  paymentCode: string
  settlementOrderCode: string
  direction: PaymentDirection
  amount: number
  paidAt: string
  channel: PaymentChannel
  voucherNo?: string | null
  remark?: string | null
  exchangeRate?: number | null
}

// ---- 阶段 3 第 3 站：账期管理、账龄分析与对账单核销 ----

export const CreditTermTypeSchema = z.enum(["PREPAID", "NET_DAYS", "MONTHLY_CLOSE"])
export type CreditTermType = z.infer<typeof CreditTermTypeSchema>
export const CreditTermTypeLabels: Record<CreditTermType, string> = {
  PREPAID: "预付/现结",
  NET_DAYS: "出账后 N 天",
  MONTHLY_CLOSE: "月结固定日",
}

export const CounterpartyCreditTermResponseSchema = z
  .object({
    id: z.number().nullable(),
    termCode: z.string(),
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    termType: CreditTermTypeSchema,
    netDays: z.number(),
    cutoffDay: z.number().nullable(),
    paymentDay: z.number().nullable(),
    defaultCurrency: z.string(),
    creditLimitBase: BigDecimal.nullable(),
    status: z.number(),
    createdAt: z.string().nullable().optional(),
    updatedAt: z.string().nullable().optional(),
  })
  .strict()
export type CounterpartyCreditTermResponse = z.infer<typeof CounterpartyCreditTermResponseSchema>
export const CounterpartyCreditTermPageSchema = pageSchema(CounterpartyCreditTermResponseSchema)

export interface UpsertCreditTermRequest {
  termCode: string
  counterpartyType: CounterpartyType
  counterpartyCode: string
  termType: CreditTermType
  netDays?: number
  cutoffDay?: number | null
  paymentDay?: number | null
  defaultCurrency?: string
  creditLimitBase?: number | null
  status?: number
}

export interface UpdateCreditTermRequest {
  termType: CreditTermType
  netDays?: number
  cutoffDay?: number | null
  paymentDay?: number | null
  defaultCurrency?: string
  creditLimitBase?: number | null
  status?: number
}

export const AgingBucketSchema = z.enum([
  "NOT_DUE",
  "OVERDUE_1_30",
  "OVERDUE_31_60",
  "OVERDUE_61_90",
  "OVERDUE_90_PLUS",
])
export type AgingBucket = z.infer<typeof AgingBucketSchema>
export const AgingBucketLabels: Record<AgingBucket, string> = {
  NOT_DUE: "未到期",
  OVERDUE_1_30: "逾期 1-30 天",
  OVERDUE_31_60: "逾期 31-60 天",
  OVERDUE_61_90: "逾期 61-90 天",
  OVERDUE_90_PLUS: "逾期 90 天以上",
}

export const AgingBucketSummarySchema = z
  .object({
    bucket: AgingBucketSchema,
    count: z.number(),
    unpaidAmountBase: BigDecimal,
  })
  .strict()

export const AgingRowResponseSchema = z
  .object({
    settlementOrderCode: z.string(),
    direction: SettlementDirectionSchema,
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    counterpartyName: z.string(),
    currencyCode: z.string(),
    status: SettlementOrderStatusSchema,
    periodStart: z.string(),
    periodEnd: z.string(),
    dueDate: z.string(),
    overdueDays: z.number(),
    bucket: AgingBucketSchema,
    totalAmount: BigDecimal,
    paidAmount: BigDecimal,
    unpaidAmount: BigDecimal,
    unpaidAmountBase: BigDecimal,
  })
  .strict()
export type AgingRowResponse = z.infer<typeof AgingRowResponseSchema>
export const AgingRowPageSchema = pageSchema(AgingRowResponseSchema)

export const AgingAnalysisResponseSchema = z
  .object({
    asOfDate: z.string(),
    direction: SettlementDirectionSchema.nullable(),
    counterpartyType: CounterpartyTypeSchema.nullable(),
    totalCount: z.number(),
    totalUnpaidAmountBase: BigDecimal,
    buckets: z.array(AgingBucketSummarySchema),
    rows: z.array(AgingRowResponseSchema),
  })
  .strict()
export type AgingAnalysisResponse = z.infer<typeof AgingAnalysisResponseSchema>

export const ReconciliationStatusSchema = z.enum([
  "DRAFT",
  "SENT",
  "DISPUTED",
  "CONFIRMED",
  "CANCELLED",
])
export type ReconciliationStatus = z.infer<typeof ReconciliationStatusSchema>
export const ReconciliationStatusLabels: Record<ReconciliationStatus, string> = {
  DRAFT: "草稿",
  SENT: "已发出",
  DISPUTED: "有差异",
  CONFIRMED: "已确认",
  CANCELLED: "已作废",
}

export const DiscrepancyTypeSchema = z.enum([
  "PRICE_DIFF",
  "QTY_DIFF",
  "MISSING_ITEM",
  "EXTRA_ITEM",
  "OTHER",
])
export type DiscrepancyType = z.infer<typeof DiscrepancyTypeSchema>
export const DiscrepancyTypeLabels: Record<DiscrepancyType, string> = {
  PRICE_DIFF: "单价差异",
  QTY_DIFF: "数量差异",
  MISSING_ITEM: "漏单差异",
  EXTRA_ITEM: "多单差异",
  OTHER: "其他差异",
}

export const DiscrepancyResolutionSchema = z.enum([
  "ADJUST_SETTLEMENT",
  "DEFER_NEXT_PERIOD",
  "REJECTED",
])
export type DiscrepancyResolution = z.infer<typeof DiscrepancyResolutionSchema>
export const DiscrepancyResolutionLabels: Record<DiscrepancyResolution, string> = {
  ADJUST_SETTLEMENT: "本期调账",
  DEFER_NEXT_PERIOD: "挂账下期",
  REJECTED: "驳回差异",
}

export const ReconciliationDiscrepancyResponseSchema = z
  .object({
    id: z.number().nullable(),
    discrepancyCode: z.string(),
    sourceCode: z.string().nullable(),
    discrepancyType: DiscrepancyTypeSchema,
    systemAmount: BigDecimal,
    counterpartyAmount: BigDecimal,
    diffAmount: BigDecimal,
    resolution: DiscrepancyResolutionSchema.nullable(),
    resolutionNote: z.string().nullable(),
    generatedItemCode: z.string().nullable(),
    resolvedBy: z.string().nullable(),
    resolvedAt: z.string().nullable(),
  })
  .strict()
export type ReconciliationDiscrepancyResponse = z.infer<
  typeof ReconciliationDiscrepancyResponseSchema
>

export const ReconciliationStatementResponseSchema = z
  .object({
    id: z.number().nullable(),
    statementCode: z.string(),
    settlementOrderCode: z.string(),
    direction: SettlementDirectionSchema,
    counterpartyType: CounterpartyTypeSchema,
    counterpartyCode: z.string(),
    counterpartyName: z.string(),
    currencyCode: z.string(),
    periodStart: z.string(),
    periodEnd: z.string(),
    systemAmount: BigDecimal,
    counterpartyAmount: BigDecimal.nullable(),
    discrepancyAmount: BigDecimal,
    status: ReconciliationStatusSchema,
    sentAt: z.string().nullable(),
    confirmedAt: z.string().nullable(),
    confirmedBy: z.string().nullable(),
    remark: z.string().nullable(),
    discrepancies: z.array(ReconciliationDiscrepancyResponseSchema),
    createdAt: z.string().nullable().optional(),
    updatedAt: z.string().nullable().optional(),
  })
  .strict()
export type ReconciliationStatementResponse = z.infer<typeof ReconciliationStatementResponseSchema>
export const ReconciliationStatementPageSchema = pageSchema(ReconciliationStatementResponseSchema)

export interface CreateReconciliationStatementRequest {
  statementCode?: string
  settlementOrderCode: string
  remark?: string | null
}

export interface CounterpartyFeedbackRequest {
  counterpartyAmount: number
  discrepancies?: {
    discrepancyCode?: string
    sourceCode?: string | null
    discrepancyType: DiscrepancyType
    systemAmount: number
    counterpartyAmount: number
  }[]
  remark?: string | null
}

export interface ResolveDiscrepancyRequest {
  resolution: DiscrepancyResolution
  resolutionNote?: string | null
}

/** 前端试算收付款汇兑损益（正=汇兑收益，负=汇兑损失）。 */
export function previewFxGainLoss(params: {
  direction: SettlementDirection
  amount: number
  bookRate: number
  payRate: number
}): { bookAmountBase: number; paidAmountBase: number; fxGainLossBase: number } {
  const round4 = (n: number) => Math.round(n * 10000) / 10000
  const bookAmountBase = round4(params.amount * params.bookRate)
  const paidAmountBase = round4(params.amount * params.payRate)
  const fxGainLossBase =
    params.direction === "PAYABLE"
      ? round4(bookAmountBase - paidAmountBase)
      : round4(paidAmountBase - bookAmountBase)
  return { bookAmountBase, paidAmountBase, fxGainLossBase }
}
