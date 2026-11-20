import type { Page } from "@/lib/schemas/common"
import {
  type CancelItemsRequest,
  type CreateTransferOrderRequest,
  type CreateTransferPlanRequest,
  type ImportQuotaBatchRequest,
  type QuotaRemainingResponse,
  QuotaRemainingResponseSchema,
  type TransferFlowResponse,
  TransferFlowResponseSchema,
  TransferOrderPageSchema,
  type TransferOrderResponse,
  TransferOrderResponseSchema,
  TransferPlanPageSchema,
  type TransferPlanResponse,
  TransferPlanResponseSchema,
} from "@/lib/schemas/transfer"
import { apiDelete, apiGet, apiPost, apiPut } from "./client"

// ---- 调拨单（/api/transfer-order）----

export function listTransferOrders(page = 0, size = 20): Promise<Page<TransferOrderResponse>> {
  return apiGet(`/transfer-order?page=${page}&size=${size}`, TransferOrderPageSchema)
}

export function getTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiGet(`/transfer-order/code/${code}`, TransferOrderResponseSchema)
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

export function listTransferPlans(page = 0, size = 20): Promise<Page<TransferPlanResponse>> {
  return apiGet(`/transfer-plan?page=${page}&size=${size}`, TransferPlanPageSchema)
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
