import { z } from "zod"
import { ShipmentStatusSchema } from "./common"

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
