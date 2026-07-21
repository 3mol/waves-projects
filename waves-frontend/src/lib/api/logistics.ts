import type { Page } from "@/lib/schemas/common"
import {
  FreightTemplatePageSchema,
  type FreightTemplateResponse,
  LogisticsChannelPageSchema,
  type LogisticsChannelResponse,
  ShipmentPageSchema,
  type ShipmentResponse,
  ShipmentResponseSchema,
} from "@/lib/schemas/logistics"
import { apiGet } from "./client"

export function listShipments(page = 0, size = 20): Promise<Page<ShipmentResponse>> {
  return apiGet(`/shipment?page=${page}&size=${size}`, ShipmentPageSchema)
}

export function getShipment(code: string): Promise<ShipmentResponse> {
  return apiGet(`/shipment/code/${code}`, ShipmentResponseSchema)
}

export function listLogisticsChannels(
  page = 0,
  size = 20,
): Promise<Page<LogisticsChannelResponse>> {
  return apiGet(`/logistics-channel?page=${page}&size=${size}`, LogisticsChannelPageSchema)
}

export function listFreightTemplates(page = 0, size = 20): Promise<Page<FreightTemplateResponse>> {
  return apiGet(`/freight-template?page=${page}&size=${size}`, FreightTemplatePageSchema)
}
