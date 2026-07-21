import type { Page } from "@/lib/schemas/common"
import {
  type Payment,
  PaymentPageSchema,
  type SettlementItem,
  SettlementItemPageSchema,
  SettlementOrderListSchema,
  SettlementOrderPageSchema,
  type SettlementOrderResponse,
} from "@/lib/schemas/settlement"
import { apiGet } from "./client"

export function listSettlementOrders(page = 0, size = 20): Promise<Page<SettlementOrderResponse>> {
  return apiGet(`/settlement-order?page=${page}&size=${size}`, SettlementOrderPageSchema)
}

export function getSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiGet(`/settlement-order/code/${code}`, SettlementOrderListSchema.element)
}

export function listSettlementItems(page = 0, size = 20): Promise<Page<SettlementItem>> {
  return apiGet(`/settlement-item?page=${page}&size=${size}`, SettlementItemPageSchema)
}

export function listPayments(page = 0, size = 20): Promise<Page<Payment>> {
  return apiGet(`/payment?page=${page}&size=${size}`, PaymentPageSchema)
}
