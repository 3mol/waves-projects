import type { Page } from "@/lib/schemas/common"
import {
  FreightTemplatePageSchema,
  type FreightTemplateResponse,
  LogisticsChannelPageSchema,
  type LogisticsChannelResponse,
  ShipmentEventResponseSchema,
  ShipmentPageSchema,
  type ShipmentResponse,
  ShipmentResponseSchema,
} from "@/lib/schemas/logistics"
import { apiGet, apiPost, apiPut } from "./client"

export function listShipments(page = 0, size = 20): Promise<Page<ShipmentResponse>> {
  return apiGet(`/shipment?page=${page}&size=${size}`, ShipmentPageSchema)
}

export function getShipment(code: string): Promise<ShipmentResponse> {
  return apiGet(`/shipment/code/${code}`, ShipmentResponseSchema)
}

export function printShipmentLabel(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${code}/print-label`, ShipmentResponseSchema)
}

export function pickupShipment(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${code}/pick-up`, ShipmentResponseSchema)
}

export function completeShipment(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${code}/complete`, ShipmentResponseSchema)
}

export function markShipmentDelivered(code: string): Promise<unknown> {
  return apiPost(`/shipment/code/${code}/event`, ShipmentEventResponseSchema, {
    description: "已签收",
    statusCode: "DELIVERED",
  })
}

export function markShipmentException(
  code: string,
  description: string,
): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${code}/exception`, ShipmentResponseSchema, { description })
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
