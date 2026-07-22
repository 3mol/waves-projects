import type { Page } from "@/lib/schemas/common"
import {
  TransferOrderListSchema,
  TransferOrderPageSchema,
  type TransferOrderResponse,
} from "@/lib/schemas/transfer"
import { apiGet, apiPut } from "./client"

export function listTransferOrders(page = 0, size = 20): Promise<Page<TransferOrderResponse>> {
  return apiGet(`/transfer-order?page=${page}&size=${size}`, TransferOrderPageSchema)
}

export function getTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiGet(`/transfer-order/code/${code}`, TransferOrderListSchema.element)
}

export function confirmTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiPut(`/transfer-order/code/${code}/confirm`, TransferOrderListSchema.element)
}

export function cancelTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiPut(`/transfer-order/code/${code}/cancel`, TransferOrderListSchema.element)
}
