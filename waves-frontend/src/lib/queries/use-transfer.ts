import {
  getQuotaRemaining,
  getTransferFulfillment,
  getTransferFulfillmentStats,
  getTransferOrder,
  getTransferOrderStats,
  getTransferPlan,
  getTransferPlanStats,
  listTransferFulfillments,
  listTransferOrders,
  listTransferPlans,
} from "@/lib/api/transfer"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

/** 列表（可带服务端状态筛选；筛选变化换 queryKey 缓存互不污染）。 */
export function useTransferOrderList(statuses?: string[]) {
  const key =
    statuses && statuses.length > 0 ? `transfer-order:${statuses.join(",")}` : "transfer-order"
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listTransferOrders(page, size, statuses),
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

export function useTransferPlanList(statuses?: string[]) {
  const key =
    statuses && statuses.length > 0 ? `transfer-plan:${statuses.join(",")}` : "transfer-plan"
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listTransferPlans(page, size, statuses),
  })
}

export function useTransferPlanStats() {
  return useQuery({
    queryKey: ["transfer-plan", "stats"],
    queryFn: getTransferPlanStats,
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

export function useTransferFulfillmentList(statuses?: string[]) {
  const key =
    statuses && statuses.length > 0
      ? `transfer-fulfillment:${statuses.join(",")}`
      : "transfer-fulfillment"
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listTransferFulfillments(page, size, statuses),
  })
}

export function useTransferFulfillmentStats() {
  return useQuery({
    queryKey: ["transfer-fulfillment", "stats"],
    queryFn: getTransferFulfillmentStats,
  })
}

export function useTransferFulfillment(code: string | undefined) {
  return useQuery({
    queryKey: ["transfer-fulfillment", "detail", code],
    queryFn: () => getTransferFulfillment(code as string),
    enabled: !!code,
  })
}
