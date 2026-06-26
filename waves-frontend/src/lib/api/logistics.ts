import { apiGet } from "./client"
import {
  ShipmentListSchema,
  type ShipmentResponse,
} from "@/lib/schemas/logistics"

export function listShipments(): Promise<ShipmentResponse[]> {
  return apiGet("/shipment", ShipmentListSchema)
}

export function getShipment(code: string): Promise<ShipmentResponse> {
  return apiGet(`/shipment/code/${code}`, ShipmentListSchema.element)
}
