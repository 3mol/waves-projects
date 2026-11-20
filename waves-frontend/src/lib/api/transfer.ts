import type { Page } from "@/lib/schemas/common"
import {
  type AddBoxRequest,
  type CancelItemsRequest,
  type CreateFulfillmentRequest,
  type CreateTransferOrderRequest,
  type CreateTransferPlanRequest,
  type DispatchFulfillmentRequest,
  type DispatchResponse,
  DispatchResponseSchema,
  type FulfillmentMemberResponse,
  FulfillmentMemberResponseSchema,
  FulfillmentPageSchema,
  type FulfillmentResponse,
  FulfillmentResponseSchema,
  type ImportQuotaBatchRequest,
  type MeasureBoxRequest,
  type QuotaRemainingResponse,
  QuotaRemainingResponseSchema,
  type TransferFlowResponse,
  TransferFlowResponseSchema,
  type TransferFulfillmentStats,
  TransferFulfillmentStatsSchema,
  TransferOrderPageSchema,
  type TransferOrderResponse,
  TransferOrderResponseSchema,
  type TransferOrderStats,
  TransferOrderStatsSchema,
  TransferPlanPageSchema,
  type TransferPlanResponse,
  TransferPlanResponseSchema,
  type TransferPlanStats,
  TransferPlanStatsSchema,
} from "@/lib/schemas/transfer"
import { apiDelete, apiGet, apiPost, apiPut } from "./client"

// ---- 调拨单（/api/transfer-order）----

export function listTransferOrders(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<TransferOrderResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  for (const st of statuses ?? []) qs.append("status", st)
  return apiGet(`/transfer-order?${qs}`, TransferOrderPageSchema)
}

export function getTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiGet(`/transfer-order/code/${code}`, TransferOrderResponseSchema)
}

/** 统计（页面契约四件套之二，KPI 卡数据源）。 */
export function getTransferOrderStats(): Promise<TransferOrderStats> {
  return apiGet("/transfer-order/stats", TransferOrderStatsSchema)
}

export function createTransferOrder(
  request: CreateTransferOrderRequest,
): Promise<TransferOrderResponse> {
  return apiPost("/transfer-order", TransferOrderResponseSchema, request)
}

export function confirmTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiPut(`/transfer-order/code/${code}/confirm`, TransferOrderResponseSchema)
}

export function cancelTransferOrder(code: string, reason?: string): Promise<TransferOrderResponse> {
  return apiPut(
    `/transfer-order/code/${code}/cancel`,
    TransferOrderResponseSchema,
    reason ? { reason } : undefined,
  )
}

export function cancelTransferItems(
  code: string,
  request: CancelItemsRequest,
): Promise<TransferOrderResponse> {
  return apiPut(`/transfer-order/code/${code}/cancel-items`, TransferOrderResponseSchema, request)
}

/** 数量流水（审计/回溯）。 */
export function listTransferFlows(code: string): Promise<TransferFlowResponse[]> {
  return apiGet(`/transfer-order/code/${code}/flows`, TransferFlowResponseSchema.array())
}

// ---- 调拨计划（/api/transfer-plan）----

export function listTransferPlans(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<TransferPlanResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  for (const st of statuses ?? []) qs.append("status", st)
  return apiGet(`/transfer-plan?${qs}`, TransferPlanPageSchema)
}

export function getTransferPlanStats(): Promise<TransferPlanStats> {
  return apiGet("/transfer-plan/stats", TransferPlanStatsSchema)
}

export function getTransferPlan(code: string): Promise<TransferPlanResponse> {
  return apiGet(`/transfer-plan/code/${code}`, TransferPlanResponseSchema)
}

export function createTransferPlan(
  request: CreateTransferPlanRequest,
): Promise<TransferPlanResponse> {
  return apiPost("/transfer-plan", TransferPlanResponseSchema, request)
}

export function submitTransferPlan(code: string): Promise<TransferPlanResponse> {
  return apiPut(`/transfer-plan/code/${code}/submit`, TransferPlanResponseSchema)
}

export function finishTransferPlan(code: string): Promise<TransferPlanResponse> {
  return apiPut(`/transfer-plan/code/${code}/finish`, TransferPlanResponseSchema)
}

export function cancelTransferPlan(code: string): Promise<TransferPlanResponse> {
  return apiPut(`/transfer-plan/code/${code}/cancel`, TransferPlanResponseSchema)
}

/** 余量（实时计算：Σ批次 − Σ活跃占用）。 */
export function getQuotaRemaining(code: string): Promise<QuotaRemainingResponse[]> {
  return apiGet(`/transfer-plan/code/${code}/remaining`, QuotaRemainingResponseSchema.array())
}

/** 导入单个额度批次（单聚合原子；importTaskCode 为幂等键）。 */
export function importQuotaBatch(
  code: string,
  request: ImportQuotaBatchRequest,
): Promise<TransferPlanResponse> {
  return apiPost(`/transfer-plan/code/${code}/quota-batches`, TransferPlanResponseSchema, request)
}

export function removeQuotaBatch(code: string, batchCode: string): Promise<TransferPlanResponse> {
  return apiDelete(
    `/transfer-plan/code/${code}/quota-batches/${encodeURIComponent(batchCode)}`,
    TransferPlanResponseSchema,
  )
}

// ---- 调拨履约（/api/transfer-fulfillment）----

export function listTransferFulfillments(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<FulfillmentResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  for (const st of statuses ?? []) qs.append("status", st)
  return apiGet(`/transfer-fulfillment?${qs}`, FulfillmentPageSchema)
}

export function getTransferFulfillmentStats(): Promise<TransferFulfillmentStats> {
  return apiGet("/transfer-fulfillment/stats", TransferFulfillmentStatsSchema)
}

export function getTransferFulfillment(code: string): Promise<FulfillmentResponse> {
  return apiGet(`/transfer-fulfillment/code/${code}`, FulfillmentResponseSchema)
}

/** 成员调拨单对账视图（joined 与否）。 */
export function listFulfillmentMembers(code: string): Promise<FulfillmentMemberResponse[]> {
  return apiGet(
    `/transfer-fulfillment/code/${code}/orders`,
    FulfillmentMemberResponseSchema.array(),
  )
}

export function createTransferFulfillment(
  request: CreateFulfillmentRequest,
): Promise<FulfillmentResponse> {
  return apiPost("/transfer-fulfillment", FulfillmentResponseSchema, request)
}

/** 交运前追加成员调拨单。 */
export function addFulfillmentMember(
  code: string,
  transferOrderCode: string,
): Promise<FulfillmentResponse> {
  return apiPost(`/transfer-fulfillment/code/${code}/members`, FulfillmentResponseSchema, {
    transferOrderCode,
  })
}

export function dispatchToWarehouse(code: string): Promise<FulfillmentResponse> {
  return apiPut(
    `/transfer-fulfillment/code/${code}/dispatch-to-warehouse`,
    FulfillmentResponseSchema,
  )
}

export function addFulfillmentBox(
  code: string,
  request: AddBoxRequest,
): Promise<FulfillmentResponse> {
  return apiPost(`/transfer-fulfillment/code/${code}/boxes`, FulfillmentResponseSchema, request)
}

export function removeFulfillmentBox(code: string, boxCode: string): Promise<FulfillmentResponse> {
  return apiDelete(
    `/transfer-fulfillment/code/${code}/boxes/${encodeURIComponent(boxCode)}`,
    FulfillmentResponseSchema,
  )
}

export function measureFulfillmentBox(
  code: string,
  boxCode: string,
  request: MeasureBoxRequest,
): Promise<FulfillmentResponse> {
  return apiPut(
    `/transfer-fulfillment/code/${code}/boxes/${encodeURIComponent(boxCode)}/measurements`,
    FulfillmentResponseSchema,
    request,
  )
}

export function completePacking(code: string): Promise<FulfillmentResponse> {
  return apiPut(`/transfer-fulfillment/code/${code}/complete-packing`, FulfillmentResponseSchema)
}

export function repackFulfillment(code: string): Promise<FulfillmentResponse> {
  return apiPut(`/transfer-fulfillment/code/${code}/repack`, FulfillmentResponseSchema)
}

/** 交运（创建物流货件，返回 shipmentCode + trackingNo）。 */
export function dispatchFulfillment(
  code: string,
  request: DispatchFulfillmentRequest,
): Promise<DispatchResponse> {
  return apiPost(`/transfer-fulfillment/code/${code}/dispatch`, DispatchResponseSchema, request)
}

export function cancelTransferFulfillment(code: string): Promise<FulfillmentResponse> {
  return apiPut(`/transfer-fulfillment/code/${code}/cancel`, FulfillmentResponseSchema)
}
