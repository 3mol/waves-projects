import { z } from "zod"
import { SalesStatusSchema } from "./common"

const AttributeValueTypeSchema = z.enum(["TEXT", "NUMBER", "ENUM"])

export const AttributeTripleSchema = z.object({
  code: z.string(),
  name: z.string(),
  value: z.string(),
  unit: z.string(),
  valueType: AttributeValueTypeSchema,
})
export type AttributeTriple = z.infer<typeof AttributeTripleSchema>

export const GoodsResponseSchema = z.object({
  id: z.number().nullable(),
  platformSku: z.string(),
  relatedSkuCode: z.string().nullable(),
  relatedSkuName: z.string().nullable(),
  salesId: z.string(),
  name: z.string(),
  salesStatus: SalesStatusSchema,
  salesPlatform: z.string(),
  productAttributes: z.array(AttributeTripleSchema),
  platformAttributes: z.array(AttributeTripleSchema),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type GoodsResponse = z.infer<typeof GoodsResponseSchema>

export const GoodsListSchema = z.array(GoodsResponseSchema)

export const CategoryResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  name: z.string(),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type CategoryResponse = z.infer<typeof CategoryResponseSchema>
export const CategoryListSchema = z.array(CategoryResponseSchema)
