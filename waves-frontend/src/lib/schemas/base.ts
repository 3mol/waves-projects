import { z } from "zod"
import { pageSchema } from "./common"

export const DictTypeResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    description: z.string(),
    builtIn: z.boolean(),
    status: z.number(),
  })
  .strict()
export type DictTypeResponse = z.infer<typeof DictTypeResponseSchema>

export const DictTypePageSchema = pageSchema(DictTypeResponseSchema)

export type CreateDictTypeRequest = {
  code: string
  name: string
  description?: string
}

export type UpdateDictTypeRequest = {
  name: string
  description?: string
  status: number
}

export const DictItemResponseSchema = z
  .object({
    id: z.number().nullable(),
    dictTypeCode: z.string(),
    itemCode: z.string(),
    itemLabel: z.string(),
    sortOrder: z.number(),
    extraJson: z.string().nullable(),
    status: z.number(),
  })
  .strict()
export type DictItemResponse = z.infer<typeof DictItemResponseSchema>

export type CreateDictItemRequest = {
  itemCode: string
  itemLabel: string
  sortOrder?: number
  extraJson?: string | null
}

export type UpdateDictItemRequest = {
  itemLabel: string
  sortOrder?: number
  extraJson?: string | null
  status: number
}

export const DictOptionResponseSchema = z
  .object({
    code: z.string(),
    label: z.string(),
  })
  .strict()
export type DictOptionResponse = z.infer<typeof DictOptionResponseSchema>

export const DictValidationResponseSchema = z
  .object({
    typeCode: z.string(),
    valid: z.boolean(),
    invalidCodes: z.array(z.string()),
  })
  .strict()
export type DictValidationResponse = z.infer<typeof DictValidationResponseSchema>
