import { apiGet } from "./client"
import {
  SettlementOrderListSchema,
  type SettlementOrderResponse,
} from "@/lib/schemas/settlement"

export function listSettlementOrders(): Promise<SettlementOrderResponse[]> {
  return apiGet("/settlement-order", SettlementOrderListSchema)
}

export function getSettlementOrder(
  code: string,
): Promise<SettlementOrderResponse> {
  return apiGet(`/settlement-order/code/${code}`, SettlementOrderListSchema.element)
}
