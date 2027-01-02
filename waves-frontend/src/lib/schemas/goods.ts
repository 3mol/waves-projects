import { z } from "zod"
import {
  type AttributeValueType,
  AttributeValueTypeSchema,
  type SalesStatus,
  SalesStatusSchema,
  SkuTypeSchema,
  pageSchema,
} from "./common"

export const AttributeTripleSchema = z
  .object({
    code: z.string(),
    name: z.string(),
    value: z.string(),
    unit: z.string(),
    valueType: AttributeValueTypeSchema,
  })
  .strict()
export type AttributeTriple = z.infer<typeof AttributeTripleSchema>

export const GoodsResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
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
  .strict()
export type GoodsResponse = z.infer<typeof GoodsResponseSchema>

export const GoodsPageSchema = pageSchema(GoodsResponseSchema)
export const GoodsListSchema = z.array(GoodsResponseSchema)

export const CategoryResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type CategoryResponse = z.infer<typeof CategoryResponseSchema>
export const CategoryPageSchema = pageSchema(CategoryResponseSchema)

// SPU
const BigDecimal = z.union([z.number(), z.string()])

export const ResolvedAttributeResponseSchema = z
  .object({
    code: z.string(),
    name: z.string(),
    valueType: AttributeValueTypeSchema,
    unit: z.string(),
    options: z.array(z.string()),
    required: z.boolean(),
  })
  .strict()
export type ResolvedAttributeResponse = z.infer<typeof ResolvedAttributeResponseSchema>

export const SpuResponseSchema = z
  .object({
    id: z.number().nullable(),
    spuCode: z.string(),
    name: z.string(),
    description: z.string(),
    categoryCode: z.string(),
    categoryName: z.string(),
    brand: z.string(),
    images: z.string(),
    status: z.number(),
    attributeGroupCodes: z.array(z.string()),
    extraAttributeCodes: z.array(z.string()),
    resolvedAttributes: z.array(ResolvedAttributeResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SpuResponse = z.infer<typeof SpuResponseSchema>
export const SpuPageSchema = pageSchema(SpuResponseSchema)

export const SkuSummaryResponseSchema = z
  .object({
    id: z.number().nullable(),
    skuCode: z.string(),
    name: z.string(),
    type: z.string(),
    price: BigDecimal,
    status: z.number(),
    images: z.string(),
  })
  .strict()
export type SkuSummaryResponse = z.infer<typeof SkuSummaryResponseSchema>

export const SpuDetailResponseSchema = SpuResponseSchema.extend({
  skus: z.array(SkuSummaryResponseSchema),
})
export type SpuDetailResponse = z.infer<typeof SpuDetailResponseSchema>

// 请求体类型：表单为手写 + 原生校验（RHF/zodResolver 已随死依赖移除），仅保留类型约束
export type UpdateSpuRequest = {
  name: string
  description: string
  categoryCode: string
  brand: string
  images: string
  attributeGroupCodes: string[]
  extraAttributeCodes: string[]
}

export type CreateGoodsRequest = {
  shopCode: string
  platformSku: string
  relatedSkuCode?: string | null
  salesId: string
  name: string
  salesStatus?: SalesStatus
  salesPlatform?: string
  productAttributeGroupCodes?: string[]
  extraProductAttributeCodes?: string[]
  productAttributes?: AttributeRequest[]
  platformAttributeGroupCodes?: string[]
  extraPlatformAttributeCodes?: string[]
  platformAttributes?: AttributeRequest[]
}

export type BindShopRequest = {
  shopCode: string
}

// SKU
export const BundleComponentResponseSchema = z
  .object({
    componentSkuId: z.number().nullable(),
    componentSkuCode: z.string(),
    componentSkuName: z.string(),
    quantity: z.number(),
  })
  .strict()
export type BundleComponentResponse = z.infer<typeof BundleComponentResponseSchema>

export const SkuResponseSchema = z
  .object({
    id: z.number().nullable(),
    spuCode: z.string(),
    skuCode: z.string(),
    name: z.string(),
    type: SkuTypeSchema,
    price: BigDecimal,
    status: z.number(),
    attributes: z.array(AttributeTripleSchema),
    components: z.array(BundleComponentResponseSchema).nullable(),
    images: z.string(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SkuResponse = z.infer<typeof SkuResponseSchema>
export const SkuPageSchema = pageSchema(SkuResponseSchema)
export const SkuListSchema = z.array(SkuResponseSchema)
export const SkuSummaryListSchema = z.array(SkuSummaryResponseSchema)

export type AttributeRequest = {
  code: string
  value: string
}

export type BundleComponentRequest = {
  componentSkuId: number
  quantity: number
}

export type CreateBundleSkuRequest = {
  spuCode: string
  skuCode: string
  name: string
  price: number
  components: BundleComponentRequest[]
  images?: string
}

export type UpdateSkuRequest = {
  name: string
  price: number
  attributes: AttributeRequest[]
  images?: string
}

// AttributeDef
export const AttributeDefResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    valueType: AttributeValueTypeSchema,
    unit: z.string(),
    options: z.array(z.string()),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type AttributeDefResponse = z.infer<typeof AttributeDefResponseSchema>
export const AttributeDefPageSchema = pageSchema(AttributeDefResponseSchema)

export type UpdateAttributeDefRequest = {
  name: string
  valueType: AttributeValueType
  unit: string
  options: string[]
}

// AttributeGroup
export const AttributeGroupItemResponseSchema = z
  .object({
    attributeCode: z.string(),
    attributeName: z.string(),
    valueType: AttributeValueTypeSchema,
    unit: z.string(),
    options: z.array(z.string()),
    required: z.boolean(),
  })
  .strict()
export type AttributeGroupItemResponse = z.infer<typeof AttributeGroupItemResponseSchema>

export const AttributeGroupResponseSchema = z
  .object({
    id: z.number().nullable(),
    groupCode: z.string(),
    name: z.string(),
    items: z.array(AttributeGroupItemResponseSchema),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type AttributeGroupResponse = z.infer<typeof AttributeGroupResponseSchema>
export const AttributeGroupPageSchema = pageSchema(AttributeGroupResponseSchema)

export type UpdateAttributeGroupRequest = {
  name: string
  items: { attributeCode: string; required: boolean }[]
}
