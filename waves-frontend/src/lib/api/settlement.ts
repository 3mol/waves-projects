import { apiGet } from "./client"
import {
  SettlementOrderListSchema,
  SettlementItemListSchema,
  PaymentListSchema,
  type SettlementOrderResponse,
  type SettlementItem,
  type Payment,
} from "@/lib/schemas/settlement"

export function listSettlementOrders(): Promise<SettlementOrderResponse[]> {
  return apiGet("/settlement-order", SettlementOrderListSchema)
}

export function getSettlementOrder(
  code: string,
): Promise<SettlementOrderResponse> {
  return apiGet(`/settlement-order/code/${code}`, SettlementOrderListSchema.element)
}

export function listSettlementItems(): Promise<SettlementItem[]> {
  return apiGet("/settlement-item", SettlementItemListSchema)
}

export function listPayments(): Promise<Payment[]> {
  return apiGet("/payment", PaymentListSchema)
}
