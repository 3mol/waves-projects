import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type CreatePaymentRequest,
  type CreateSettlementItemRequest,
  type CreateSettlementOrderRequest,
  type Payment,
  PaymentPageSchema,
  PaymentResponseSchema,
  type SettlementItem,
  SettlementItemPageSchema,
  SettlementItemResponseSchema,
  SettlementOrderPageSchema,
  type SettlementOrderResponse,
  SettlementOrderResponseSchema,
} from "@/lib/schemas/settlement"
import { apiGet, apiPost, apiPut } from "./client"

export interface SettlementOrderListParams {
  statuses?: string[]
  direction?: string
  counterpartyCode?: string
}

export interface SettlementItemListParams {
  unbilled?: boolean
  direction?: string
}

export function listSettlementOrders(
  page = 0,
  size = 20,
  params?: SettlementOrderListParams,
): Promise<Page<SettlementOrderResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.statuses?.length) {
    for (const s of params.statuses) qs.append("status", s)
  }
  if (params?.direction) qs.set("direction", params.direction)
  if (params?.counterpartyCode) qs.set("counterpartyCode", params.counterpartyCode)
  return apiGet(`/settlement-order?${qs.toString()}`, SettlementOrderPageSchema)
}

export function getSettlementOrderStats(): Promise<StatusStats> {
  return apiGet("/settlement-order/stats", StatusStatsSchema)
}

export function getSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiGet(`/settlement-order/code/${encodeURIComponent(code)}`, SettlementOrderResponseSchema)
}

export function createSettlementOrder(
  body: CreateSettlementOrderRequest,
): Promise<SettlementOrderResponse> {
  return apiPost("/settlement-order", SettlementOrderResponseSchema, body)
}

export function confirmSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiPut(
    `/settlement-order/code/${encodeURIComponent(code)}/confirm`,
    SettlementOrderResponseSchema,
  )
}

export function reconcileSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiPut(
    `/settlement-order/code/${encodeURIComponent(code)}/reconcile`,
    SettlementOrderResponseSchema,
  )
}

export function cancelSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiPut(
    `/settlement-order/code/${encodeURIComponent(code)}/cancel`,
    SettlementOrderResponseSchema,
  )
}

export function closeSettlementOrder(code: string): Promise<SettlementOrderResponse> {
  return apiPut(
    `/settlement-order/code/${encodeURIComponent(code)}/close`,
    SettlementOrderResponseSchema,
  )
}

export function listSettlementItems(
  page = 0,
  size = 20,
  params?: SettlementItemListParams,
): Promise<Page<SettlementItem>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.unbilled !== undefined) qs.set("unbilled", String(params.unbilled))
  if (params?.direction) qs.set("direction", params.direction)
  return apiGet(`/settlement-item?${qs.toString()}`, SettlementItemPageSchema)
}

export function createSettlementItem(body: CreateSettlementItemRequest): Promise<SettlementItem> {
  return apiPost("/settlement-item", SettlementItemResponseSchema, body)
}

export function listPayments(page = 0, size = 20): Promise<Page<Payment>> {
  return apiGet(`/payment?page=${page}&size=${size}`, PaymentPageSchema)
}

export function createPayment(body: CreatePaymentRequest): Promise<Payment> {
  return apiPost("/payment", PaymentResponseSchema, body)
}
