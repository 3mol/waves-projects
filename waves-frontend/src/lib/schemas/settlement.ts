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

export const SettlementItemResponseSchema = z.object({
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
export type SettlementItem = z.infer<typeof SettlementItemResponseSchema>

export const PaymentResponseSchema = z.object({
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
export type Payment = z.infer<typeof PaymentResponseSchema>

export const SettlementOrderResponseSchema = z.object({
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
export type SettlementOrderResponse = z.infer<typeof SettlementOrderResponseSchema>

export const SettlementOrderListSchema = z.array(SettlementOrderResponseSchema)
export const SettlementOrderPageSchema = pageSchema(SettlementOrderResponseSchema)

export const SettlementItemListSchema = z.array(SettlementItemResponseSchema)
export const SettlementItemPageSchema = pageSchema(SettlementItemResponseSchema)
export const PaymentListSchema = z.array(PaymentResponseSchema)
export const PaymentPageSchema = pageSchema(PaymentResponseSchema)
