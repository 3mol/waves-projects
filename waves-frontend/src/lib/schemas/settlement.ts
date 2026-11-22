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
}
