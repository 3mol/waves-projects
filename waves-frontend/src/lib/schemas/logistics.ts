import { z } from "zod"
import { BoxStatusSchema, ChannelTypeSchema, ShipmentStatusSchema, pageSchema } from "./common"

const BigDecimal = z.union([z.number(), z.string()])
type ChannelType = z.infer<typeof ChannelTypeSchema>

export const ShipmentEventResponseSchema = z
  .object({
    id: z.number(),
    shipmentCode: z.string(),
    eventTime: z.string(),
    location: z.string(),
    description: z.string(),
    statusCode: z.string().nullable(),
  })
  .strict()
export type ShipmentEvent = z.infer<typeof ShipmentEventResponseSchema>

export const ShipmentResponseSchema = z
  .object({
    id: z.number().nullable(),
    shipmentCode: z.string(),
    packageCode: z.string(),
    channelCode: z.string(),
    trackingNo: z.string(),
    status: ShipmentStatusSchema,
    freight: BigDecimal.nullable(),
    currencyCode: z.string().optional(),
    destinationCountry: z.string(),
    destinationZone: z.string(),
    weight: BigDecimal.nullable(),
    logisticsAttributes: z.array(z.string()),
    events: z.array(ShipmentEventResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ShipmentResponse = z.infer<typeof ShipmentResponseSchema>

export const ShipmentPageSchema = pageSchema(ShipmentResponseSchema)

export interface CreateShipmentEventRequest {
  eventTime?: string
  location?: string
  description: string
  statusCode?: string
}

// 多包裹货件
export const MultiPackageShipmentBoxItemSchema = z
  .object({
    id: z.number(),
    skuCode: z.string(),
    quantity: z.number(),
  })
  .strict()
export type MultiPackageShipmentBoxItem = z.infer<typeof MultiPackageShipmentBoxItemSchema>

export const MultiPackageShipmentBoxSchema = z
  .object({
    id: z.number(),
    boxCode: z.string(),
    transferOrderCode: z.string(),
    status: BoxStatusSchema,
    items: z.array(MultiPackageShipmentBoxItemSchema),
    dispatchedAt: z.string().nullable(),
    deliveredAt: z.string().nullable(),
  })
  .strict()
export type MultiPackageShipmentBox = z.infer<typeof MultiPackageShipmentBoxSchema>

export const MultiPackageShipmentResponseSchema = z
  .object({
    id: z.number().nullable(),
    shipmentCode: z.string(),
    channelCode: z.string(),
    trackingNo: z.string(),
    destinationWarehouseCode: z.string(),
    destinationCountry: z.string(),
    destinationZone: z.string(),
    weight: BigDecimal.nullable(),
    freight: BigDecimal.nullable(),
    currencyCode: z.string().optional(),
    logisticsAttributes: z.array(z.string()),
    status: ShipmentStatusSchema,
    boxes: z.array(MultiPackageShipmentBoxSchema),
    dispatchedAt: z.string().nullable(),
    completedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type MultiPackageShipmentResponse = z.infer<typeof MultiPackageShipmentResponseSchema>

export const MultiPackageShipmentPageSchema = pageSchema(MultiPackageShipmentResponseSchema)

// 物流渠道
export const LogisticsChannelResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    carrier: z.string(),
    type: ChannelTypeSchema,
    supportedLogisticsAttributes: z.array(z.string()),
    enabled: z.boolean(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type LogisticsChannelResponse = z.infer<typeof LogisticsChannelResponseSchema>
export const LogisticsChannelPageSchema = pageSchema(LogisticsChannelResponseSchema)

export interface CreateLogisticsChannelRequest {
  code: string
  name: string
  carrier: string
  type: ChannelType
  supportedLogisticsAttributes: string[]
  enabled: boolean
}

export interface UpdateLogisticsChannelRequest {
  name?: string
  carrier?: string
  type?: ChannelType
  supportedLogisticsAttributes?: string[]
  enabled?: boolean
}

// 运费模板 & 试算
export const FreightTemplateResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    channelCode: z.string(),
    destinationZone: z.string(),
    firstWeight: BigDecimal,
    firstWeightPrice: BigDecimal,
    additionalWeight: BigDecimal,
    additionalWeightPrice: BigDecimal,
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type FreightTemplateResponse = z.infer<typeof FreightTemplateResponseSchema>
export const FreightTemplatePageSchema = pageSchema(FreightTemplateResponseSchema)

export interface CreateFreightTemplateRequest {
  code: string
  channelCode: string
  destinationZone: string
  firstWeight: number
  firstWeightPrice: number
  additionalWeight: number
  additionalWeightPrice: number
}

export interface UpdateFreightTemplateRequest {
  firstWeight?: number
  firstWeightPrice?: number
  additionalWeight?: number
  additionalWeightPrice?: number
}

export const FreightResponseSchema = z
  .object({
    channelCode: z.string(),
    destinationZone: z.string(),
    weight: BigDecimal,
    freight: BigDecimal,
    templateCode: z.string(),
  })
  .strict()
export type FreightResponse = z.infer<typeof FreightResponseSchema>

export interface CalculateFreightRequest {
  channelCode: string
  destinationZone: string
  weight: number
}
