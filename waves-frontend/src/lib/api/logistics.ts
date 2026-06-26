import { apiGet } from "./client"
import {
  ShipmentListSchema,
  LogisticsChannelListSchema,
  FreightTemplateListSchema,
  type ShipmentResponse,
  type LogisticsChannelResponse,
  type FreightTemplateResponse,
} from "@/lib/schemas/logistics"

export function listShipments(): Promise<ShipmentResponse[]> {
  return apiGet("/shipment", ShipmentListSchema)
}

export function getShipment(code: string): Promise<ShipmentResponse> {
  return apiGet(`/shipment/code/${code}`, ShipmentListSchema.element)
}

export function listLogisticsChannels(): Promise<LogisticsChannelResponse[]> {
  return apiGet("/logistics-channel", LogisticsChannelListSchema)
}

export function listFreightTemplates(): Promise<FreightTemplateResponse[]> {
  return apiGet("/freight-template", FreightTemplateListSchema)
}
