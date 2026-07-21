import { z } from "zod"
import { ChannelTypeSchema, ShipmentStatusSchema, pageSchema } from "./common"

const BigDecimal = z.union([z.number(), z.string()])

export const ShipmentEventResponseSchema = z.object({
  id: z.number(),
  shipmentCode: z.string(),
  eventTime: z.string(),
  location: z.string(),
  description: z.string(),
  statusCode: z.string().nullable(),
})
export type ShipmentEvent = z.infer<typeof ShipmentEventResponseSchema>

export const ShipmentResponseSchema = z.object({
  id: z.number().nullable(),
  shipmentCode: z.string(),
  packageCode: z.string(),
  channelCode: z.string(),
  trackingNo: z.string(),
  status: ShipmentStatusSchema,
  freight: BigDecimal.nullable(),
  destinationCountry: z.string(),
  destinationZone: z.string(),
  weight: BigDecimal.nullable(),
  logisticsAttributes: z.array(z.string()),
  events: z.array(ShipmentEventResponseSchema),
})
export type ShipmentResponse = z.infer<typeof ShipmentResponseSchema>

export const ShipmentListSchema = z.array(ShipmentResponseSchema)
export const ShipmentPageSchema = pageSchema(ShipmentResponseSchema)

// 物流渠道
export const LogisticsChannelResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  name: z.string(),
  carrier: z.string(),
  type: ChannelTypeSchema,
  supportedLogisticsAttributes: z.array(z.string()),
  enabled: z.boolean(),
})
export type LogisticsChannelResponse = z.infer<typeof LogisticsChannelResponseSchema>
export const LogisticsChannelListSchema = z.array(LogisticsChannelResponseSchema)
export const LogisticsChannelPageSchema = pageSchema(LogisticsChannelResponseSchema)

// 运费模板
export const FreightTemplateResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  channelCode: z.string(),
  destinationZone: z.string(),
  firstWeight: BigDecimal,
  firstWeightPrice: BigDecimal,
  additionalWeight: BigDecimal,
  additionalWeightPrice: BigDecimal,
})
export type FreightTemplateResponse = z.infer<typeof FreightTemplateResponseSchema>
export const FreightTemplateListSchema = z.array(FreightTemplateResponseSchema)
export const FreightTemplatePageSchema = pageSchema(FreightTemplateResponseSchema)
