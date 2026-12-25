import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type AgingAnalysisResponse,
  AgingAnalysisResponseSchema,
  AgingRowPageSchema,
  type AgingRowResponse,
  CounterpartyCreditTermPageSchema,
  type CounterpartyCreditTermResponse,
  CounterpartyCreditTermResponseSchema,
  type CounterpartyFeedbackRequest,
  type CreatePaymentRequest,
  type CreateReconciliationStatementRequest,
  type CreateSettlementItemRequest,
  type CreateSettlementOrderRequest,
  type Payment,
  PaymentPageSchema,
  PaymentResponseSchema,
  ReconciliationStatementPageSchema,
  type ReconciliationStatementResponse,
  ReconciliationStatementResponseSchema,
  type ResolveDiscrepancyRequest,
  type SettlementItem,
  SettlementItemPageSchema,
  SettlementItemResponseSchema,
  SettlementOrderPageSchema,
  type SettlementOrderResponse,
  SettlementOrderResponseSchema,
  type UpdateCreditTermRequest,
  type UpsertCreditTermRequest,
} from "@/lib/schemas/settlement"
import type { TaskResponse } from "@/lib/schemas/task"
import { apiGet, apiPost, apiPut } from "./client"
import { createExportTask } from "./task"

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

// ---- 账期与账龄 ----

export function listCreditTerms(
  page = 0,
  size = 20,
  params?: { counterpartyType?: string; counterpartyCode?: string; status?: number },
): Promise<Page<CounterpartyCreditTermResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.counterpartyType) qs.set("counterpartyType", params.counterpartyType)
  if (params?.counterpartyCode?.trim()) qs.set("counterpartyCode", params.counterpartyCode.trim())
  if (params?.status !== undefined) qs.set("status", String(params.status))
  return apiGet(`/credit-term?${qs}`, CounterpartyCreditTermPageSchema)
}

export function createCreditTerm(
  body: UpsertCreditTermRequest,
): Promise<CounterpartyCreditTermResponse> {
  return apiPost("/credit-term", CounterpartyCreditTermResponseSchema, body)
}

export function updateCreditTerm(
  termCode: string,
  body: UpdateCreditTermRequest,
): Promise<CounterpartyCreditTermResponse> {
  return apiPut(
    `/credit-term/${encodeURIComponent(termCode)}`,
    CounterpartyCreditTermResponseSchema,
    body,
  )
}

export function getSettlementAging(params?: {
  asOfDate?: string
  direction?: string
  counterpartyType?: string
}): Promise<AgingAnalysisResponse> {
  const qs = new URLSearchParams()
  if (params?.asOfDate) qs.set("asOfDate", params.asOfDate)
  if (params?.direction) qs.set("direction", params.direction)
  if (params?.counterpartyType) qs.set("counterpartyType", params.counterpartyType)
  const suffix = qs.size > 0 ? `?${qs}` : ""
  return apiGet(`/settlement-order/aging${suffix}`, AgingAnalysisResponseSchema)
}

export function listSettlementAgingRows(
  page = 0,
  size = 50,
  params?: { asOfDate?: string; direction?: string; counterpartyType?: string },
): Promise<Page<AgingRowResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.asOfDate) qs.set("asOfDate", params.asOfDate)
  if (params?.direction) qs.set("direction", params.direction)
  if (params?.counterpartyType) qs.set("counterpartyType", params.counterpartyType)
  return apiGet(`/settlement-order/aging/rows?${qs}`, AgingRowPageSchema)
}

// ---- 对账单与差异核销 ----

export function listReconciliationStatements(
  page = 0,
  size = 20,
  params?: { counterpartyCode?: string; settlementOrderCode?: string; status?: string },
): Promise<Page<ReconciliationStatementResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.counterpartyCode?.trim()) qs.set("counterpartyCode", params.counterpartyCode.trim())
  if (params?.settlementOrderCode?.trim())
    qs.set("settlementOrderCode", params.settlementOrderCode.trim())
  if (params?.status) qs.set("status", params.status)
  return apiGet(`/reconciliation-statement?${qs}`, ReconciliationStatementPageSchema)
}

export function getReconciliationStatement(code: string): Promise<ReconciliationStatementResponse> {
  return apiGet(
    `/reconciliation-statement/code/${encodeURIComponent(code)}`,
    ReconciliationStatementResponseSchema,
  )
}

export function createReconciliationStatement(
  body: CreateReconciliationStatementRequest,
): Promise<ReconciliationStatementResponse> {
  return apiPost("/reconciliation-statement", ReconciliationStatementResponseSchema, body)
}

export function sendReconciliationStatement(
  code: string,
): Promise<ReconciliationStatementResponse> {
  return apiPut(
    `/reconciliation-statement/code/${encodeURIComponent(code)}/send`,
    ReconciliationStatementResponseSchema,
  )
}

export function recordReconciliationFeedback(
  code: string,
  body: CounterpartyFeedbackRequest,
): Promise<ReconciliationStatementResponse> {
  return apiPut(
    `/reconciliation-statement/code/${encodeURIComponent(code)}/feedback`,
    ReconciliationStatementResponseSchema,
    body,
  )
}

export function resolveReconciliationDiscrepancy(
  code: string,
  discrepancyCode: string,
  body: ResolveDiscrepancyRequest,
): Promise<ReconciliationStatementResponse> {
  return apiPut(
    `/reconciliation-statement/code/${encodeURIComponent(code)}/discrepancies/${encodeURIComponent(discrepancyCode)}/resolve`,
    ReconciliationStatementResponseSchema,
    body,
  )
}

export function confirmReconciliationStatement(
  code: string,
): Promise<ReconciliationStatementResponse> {
  return apiPut(
    `/reconciliation-statement/code/${encodeURIComponent(code)}/confirm`,
    ReconciliationStatementResponseSchema,
  )
}

export function cancelReconciliationStatement(
  code: string,
): Promise<ReconciliationStatementResponse> {
  return apiPut(
    `/reconciliation-statement/code/${encodeURIComponent(code)}/cancel`,
    ReconciliationStatementResponseSchema,
  )
}

export function exportReconciliationStatement(code: string): Promise<TaskResponse> {
  return createExportTask("exporter.settlement.reconciliation", { code })
}
