import { type Page, type StatusStats, StatusStatsSchema } from "@/lib/schemas/common"
import {
  type CalculateFreightRequest,
  type CreateFreightTemplateRequest,
  type CreateLogisticsChannelRequest,
  type CreateShipmentEventRequest,
  type FreightResponse,
  FreightResponseSchema,
  FreightTemplatePageSchema,
  type FreightTemplateResponse,
  FreightTemplateResponseSchema,
  LogisticsChannelPageSchema,
  type LogisticsChannelResponse,
  LogisticsChannelResponseSchema,
  MultiPackageShipmentPageSchema,
  type MultiPackageShipmentResponse,
  MultiPackageShipmentResponseSchema,
  type ShipmentEvent,
  ShipmentEventResponseSchema,
  ShipmentPageSchema,
  type ShipmentResponse,
  ShipmentResponseSchema,
  type UpdateFreightTemplateRequest,
  type UpdateLogisticsChannelRequest,
} from "@/lib/schemas/logistics"
import { apiGet, apiPost, apiPut } from "./client"

function listWithStatusQuery(
  basePath: string,
  page: number,
  size: number,
  statuses?: string[],
): string {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (statuses?.length) {
    for (const s of statuses) qs.append("status", s)
  }
  return `${basePath}?${qs.toString()}`
}

export function listShipments(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<ShipmentResponse>> {
  return apiGet(listWithStatusQuery("/shipment", page, size, statuses), ShipmentPageSchema)
}

export function getShipmentStats(): Promise<StatusStats> {
  return apiGet("/shipment/stats", StatusStatsSchema)
}

export function getShipment(code: string): Promise<ShipmentResponse> {
  return apiGet(`/shipment/code/${encodeURIComponent(code)}`, ShipmentResponseSchema)
}

export function printShipmentLabel(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${encodeURIComponent(code)}/print-label`, ShipmentResponseSchema)
}

export function pickupShipment(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${encodeURIComponent(code)}/pick-up`, ShipmentResponseSchema)
}

export function completeShipment(code: string): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${encodeURIComponent(code)}/complete`, ShipmentResponseSchema)
}

export function addShipmentEvent(
  code: string,
  body: CreateShipmentEventRequest,
): Promise<ShipmentEvent> {
  return apiPost(
    `/shipment/code/${encodeURIComponent(code)}/event`,
    ShipmentEventResponseSchema,
    body,
  )
}

export function markShipmentDelivered(code: string): Promise<ShipmentEvent> {
  return addShipmentEvent(code, {
    description: "已签收",
    statusCode: "DELIVERED",
  })
}

export function markShipmentException(
  code: string,
  description: string,
): Promise<ShipmentResponse> {
  return apiPut(`/shipment/code/${encodeURIComponent(code)}/exception`, ShipmentResponseSchema, {
    description,
  })
}

// 多包裹货件
export function listMultiPackageShipments(
  page = 0,
  size = 20,
  statuses?: string[],
): Promise<Page<MultiPackageShipmentResponse>> {
  return apiGet(
    listWithStatusQuery("/multi-package-shipment", page, size, statuses),
    MultiPackageShipmentPageSchema,
  )
}

export function getMultiPackageShipmentStats(): Promise<StatusStats> {
  return apiGet("/multi-package-shipment/stats", StatusStatsSchema)
}

export function getMultiPackageShipment(code: string): Promise<MultiPackageShipmentResponse> {
  return apiGet(
    `/multi-package-shipment/code/${encodeURIComponent(code)}`,
    MultiPackageShipmentResponseSchema,
  )
}

export function dispatchMultiPackageShipment(code: string): Promise<MultiPackageShipmentResponse> {
  return apiPut(
    `/multi-package-shipment/code/${encodeURIComponent(code)}/dispatch`,
    MultiPackageShipmentResponseSchema,
  )
}

export function deliverMultiPackageBox(
  code: string,
  boxCode: string,
): Promise<MultiPackageShipmentResponse> {
  return apiPut(
    `/multi-package-shipment/code/${encodeURIComponent(code)}/deliver-box`,
    MultiPackageShipmentResponseSchema,
    { boxCode },
  )
}

// 物流渠道
export function listLogisticsChannels(
  page = 0,
  size = 20,
): Promise<Page<LogisticsChannelResponse>> {
  return apiGet(`/logistics-channel?page=${page}&size=${size}`, LogisticsChannelPageSchema)
}

export function createLogisticsChannel(
  body: CreateLogisticsChannelRequest,
): Promise<LogisticsChannelResponse> {
  return apiPost("/logistics-channel", LogisticsChannelResponseSchema, body)
}

export function updateLogisticsChannel(
  code: string,
  body: UpdateLogisticsChannelRequest,
): Promise<LogisticsChannelResponse> {
  return apiPut(
    `/logistics-channel/code/${encodeURIComponent(code)}`,
    LogisticsChannelResponseSchema,
    body,
  )
}

// 运费模板 & 运费试算
export function listFreightTemplates(page = 0, size = 20): Promise<Page<FreightTemplateResponse>> {
  return apiGet(`/freight-template?page=${page}&size=${size}`, FreightTemplatePageSchema)
}

export function createFreightTemplate(
  body: CreateFreightTemplateRequest,
): Promise<FreightTemplateResponse> {
  return apiPost("/freight-template", FreightTemplateResponseSchema, body)
}

export function updateFreightTemplate(
  code: string,
  body: UpdateFreightTemplateRequest,
): Promise<FreightTemplateResponse> {
  return apiPut(
    `/freight-template/code/${encodeURIComponent(code)}`,
    FreightTemplateResponseSchema,
    body,
  )
}

export function calculateFreight(body: CalculateFreightRequest): Promise<FreightResponse> {
  return apiPost("/freight/calculate", FreightResponseSchema, body)
}
