import {
  type SettlementItemListParams,
  type SettlementOrderListParams,
  getReconciliationStatement,
  getSettlementAging,
  getSettlementOrder,
  getSettlementOrderStats,
  listCreditTerms,
  listPayments,
  listReconciliationStatements,
  listSettlementAgingRows,
  listSettlementItems,
  listSettlementOrders,
} from "@/lib/api/settlement"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useSettlementOrderList(params?: SettlementOrderListParams) {
  return usePagedQuery({
    queryKey: ["settlement-order", "list", params ?? {}],
    fetcher: (page, size) => listSettlementOrders(page, size, params),
  })
}

export function useSettlementOrderStats() {
  return useQuery({
    queryKey: ["settlement-order", "stats"],
    queryFn: () => getSettlementOrderStats(),
  })
}

export function useSettlementOrderOptions(enabled = true) {
  return useQuery({
    queryKey: ["settlement-order", "options"],
    queryFn: () => listSettlementOrders(0, 100),
    select: (p) => p.content,
    enabled,
  })
}

export function useSettlementOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["settlement-order", "detail", code],
    queryFn: () => getSettlementOrder(code as string),
    enabled: !!code,
  })
}

export function useSettlementItemList(params?: SettlementItemListParams) {
  return usePagedQuery({
    queryKey: ["settlement-item", "list", params ?? {}],
    fetcher: (page, size) => listSettlementItems(page, size, params),
  })
}

export function usePaymentList() {
  return usePagedQuery({
    queryKey: ["payment", "list"],
    fetcher: (page, size) => listPayments(page, size),
  })
}

export function useCreditTermList(params?: {
  counterpartyType?: string
  counterpartyCode?: string
  status?: number
}) {
  return usePagedQuery({
    queryKey: ["credit-term", "list", params ?? {}],
    fetcher: (page, size) => listCreditTerms(page, size, params),
  })
}

export function useSettlementAging(params?: {
  asOfDate?: string
  direction?: string
  counterpartyType?: string
}) {
  return useQuery({
    queryKey: ["settlement-aging", params ?? {}],
    queryFn: () => getSettlementAging(params),
  })
}

export function useSettlementAgingRows(params?: {
  asOfDate?: string
  direction?: string
  counterpartyType?: string
}) {
  return usePagedQuery({
    queryKey: ["settlement-aging-rows", params ?? {}],
    fetcher: (page, size) => listSettlementAgingRows(page, size, params),
  })
}

export function useReconciliationStatementList(params?: {
  counterpartyCode?: string
  settlementOrderCode?: string
  status?: string
}) {
  return usePagedQuery({
    queryKey: ["reconciliation-statement", "list", params ?? {}],
    fetcher: (page, size) => listReconciliationStatements(page, size, params),
  })
}

export function useReconciliationStatement(code: string | undefined) {
  return useQuery({
    queryKey: ["reconciliation-statement", "detail", code],
    queryFn: () => getReconciliationStatement(code as string),
    enabled: Boolean(code),
  })
}
