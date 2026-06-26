import { apiGet } from "./client"
import {
  TransferOrderListSchema,
  type TransferOrderResponse,
} from "@/lib/schemas/transfer"

export function listTransferOrders(): Promise<TransferOrderResponse[]> {
  return apiGet("/transfer-order", TransferOrderListSchema)
}

export function getTransferOrder(code: string): Promise<TransferOrderResponse> {
  return apiGet(`/transfer-order/code/${code}`, TransferOrderListSchema.element)
}
