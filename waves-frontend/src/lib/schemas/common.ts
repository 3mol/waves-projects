import { z } from "zod"

export const ResponseDto = <T extends z.ZodTypeAny>(schema: T) =>
  z.object({
    code: z.number(),
    message: z.string(),
    data: schema,
  })

export const SalesStatusSchema = z.enum([
  "DRAFT",
  "ON_SALE",
  "OFF_SALE",
  "SUSPENDED",
])
export type SalesStatus = z.infer<typeof SalesStatusSchema>

export const SalesStatusLabels: Record<SalesStatus, string> = {
  DRAFT: "草稿",
  ON_SALE: "在售",
  OFF_SALE: "下架",
  SUSPENDED: "暂停",
}
