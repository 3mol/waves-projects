import {
  getQuotaRemaining,
  getTransferFulfillment,
  getTransferOrder,
  getTransferOrderStats,
  getTransferPlan,
  listTransferFulfillments,
  listTransferOrders,
  listTransferPlans,
} from "@/lib/api/transfer"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useTransferOrderList() {
  return usePagedQuery({
    queryKey: "transfer-order",
    fetcher: (page, size) => listTransferOrders(page, size),
  })
}

/** 统计（KPI 卡）：与列表同域 key 前缀，操作后一并 invalidate。 */
export function useTransferOrderStats() {
  return useQuery({
    queryKey: ["transfer-order", "stats"],
    queryFn: getTransferOrderStats,
  })
}

export function useTransferOrder(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-order", "detail", code],
    queryFn: () => getTransferOrder(code as string),
    enabled: !!code,
  })
}

export function useTransferPlanList() {
  return usePagedQuery({
    queryKey: "transfer-plan",
    fetcher: (page, size) => listTransferPlans(page, size),
  })
}

export function useTransferPlan(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-plan", "detail", code],
    queryFn: () => getTransferPlan(code as string),
    enabled: !!code,
  })
}

/** 计划余量（实时计算）：与计划详情一起消费，操作后 invalidate ["transfer-plan"]。 */
export function useQuotaRemaining(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-plan", "remaining", code],
    queryFn: () => getQuotaRemaining(code as string),
    enabled: !!code,
  })
}

export function useTransferFulfillmentList() {
  return usePagedQuery({
    queryKey: "transfer-fulfillment",
    fetcher: (page, size) => listTransferFulfillments(page, size),
  })
}

export function useTransferFulfillment(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-fulfillment", "detail", code],
    queryFn: () => getTransferFulfillment(code as string),
    enabled: !!code,
  })
}
