import { z } from "zod"
import { AttributeValueTypeSchema, SalesStatusSchema, SkuTypeSchema, pageSchema } from "./common"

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

export const GoodsPageSchema = pageSchema(GoodsResponseSchema)

export const CategoryResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  name: z.string(),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type CategoryResponse = z.infer<typeof CategoryResponseSchema>
export const CategoryPageSchema = pageSchema(CategoryResponseSchema)

export const UpdateCategoryRequestSchema = z.object({
  name: z.string().min(1, "分类名称不能为空"),
})
export type UpdateCategoryRequest = z.infer<typeof UpdateCategoryRequestSchema>

// SPU
const BigDecimal = z.union([z.number(), z.string()])

export const ResolvedAttributeResponseSchema = z.object({
  code: z.string(),
  name: z.string(),
  valueType: AttributeValueTypeSchema,
  unit: z.string(),
  options: z.array(z.string()),
  required: z.boolean(),
})
export type ResolvedAttributeResponse = z.infer<typeof ResolvedAttributeResponseSchema>

export const SpuResponseSchema = z.object({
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
export type SpuResponse = z.infer<typeof SpuResponseSchema>
export const SpuPageSchema = pageSchema(SpuResponseSchema)

export const SkuSummaryResponseSchema = z.object({
  id: z.number().nullable(),
  skuCode: z.string(),
  name: z.string(),
  type: z.string(),
  price: BigDecimal,
  status: z.number(),
})
export type SkuSummaryResponse = z.infer<typeof SkuSummaryResponseSchema>

export const SpuDetailResponseSchema = SpuResponseSchema.extend({
  skus: z.array(SkuSummaryResponseSchema),
})
export type SpuDetailResponse = z.infer<typeof SpuDetailResponseSchema>

export const UpdateSpuRequestSchema = z.object({
  name: z.string().min(1, "产品名称不能为空"),
  description: z.string(),
  categoryCode: z.string().min(1, "分类编码不能为空"),
  brand: z.string().min(1, "品牌不能为空"),
  images: z.string(),
  attributeGroupCodes: z.array(z.string()),
  extraAttributeCodes: z.array(z.string()),
})
export type UpdateSpuRequest = z.infer<typeof UpdateSpuRequestSchema>

// SKU
export const BundleComponentResponseSchema = z.object({
  componentSkuId: z.number().nullable(),
  componentSkuCode: z.string(),
  componentSkuName: z.string(),
  quantity: z.number(),
})
export type BundleComponentResponse = z.infer<typeof BundleComponentResponseSchema>

export const SkuResponseSchema = z.object({
  id: z.number().nullable(),
  spuCode: z.string(),
  skuCode: z.string(),
  name: z.string(),
  type: SkuTypeSchema,
  price: BigDecimal,
  status: z.number(),
  attributes: z.array(AttributeTripleSchema),
  components: z.array(BundleComponentResponseSchema).nullable(),
})
export type SkuResponse = z.infer<typeof SkuResponseSchema>
export const SkuPageSchema = pageSchema(SkuResponseSchema)

export const AttributeRequestSchema = z.object({
  code: z.string().min(1, "属性编码不能为空"),
  value: z.string(),
})
export type AttributeRequest = z.infer<typeof AttributeRequestSchema>

export const UpdateSkuRequestSchema = z.object({
  name: z.string().min(1, "SKU名称不能为空"),
  price: z.number().min(0, "价格不能为负数"),
  attributes: z.array(AttributeRequestSchema),
})
export type UpdateSkuRequest = z.infer<typeof UpdateSkuRequestSchema>

// AttributeDef
export const AttributeDefResponseSchema = z.object({
  id: z.number().nullable(),
  code: z.string(),
  name: z.string(),
  valueType: AttributeValueTypeSchema,
  unit: z.string(),
  options: z.array(z.string()),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type AttributeDefResponse = z.infer<typeof AttributeDefResponseSchema>
export const AttributeDefPageSchema = pageSchema(AttributeDefResponseSchema)

export const UpdateAttributeDefRequestSchema = z.object({
  name: z.string().min(1, "属性名称不能为空"),
  valueType: AttributeValueTypeSchema,
  unit: z.string(),
  options: z.array(z.string()),
})
export type UpdateAttributeDefRequest = z.infer<typeof UpdateAttributeDefRequestSchema>

// AttributeGroup
export const AttributeGroupItemResponseSchema = z.object({
  attributeCode: z.string(),
  attributeName: z.string(),
  valueType: AttributeValueTypeSchema,
  unit: z.string(),
  options: z.array(z.string()),
  required: z.boolean(),
})
export type AttributeGroupItemResponse = z.infer<typeof AttributeGroupItemResponseSchema>

export const AttributeGroupResponseSchema = z.object({
  id: z.number().nullable(),
  groupCode: z.string(),
  name: z.string(),
  items: z.array(AttributeGroupItemResponseSchema),
  createdAt: z.string(),
  updatedAt: z.string(),
})
export type AttributeGroupResponse = z.infer<typeof AttributeGroupResponseSchema>
export const AttributeGroupPageSchema = pageSchema(AttributeGroupResponseSchema)

export const AttributeGroupItemRequestSchema = z.object({
  attributeCode: z.string().min(1, "属性编码不能为空"),
  required: z.boolean(),
})
export type AttributeGroupItemRequest = z.infer<typeof AttributeGroupItemRequestSchema>

export const UpdateAttributeGroupRequestSchema = z.object({
  name: z.string().min(1, "属性组名称不能为空"),
  items: z.array(AttributeGroupItemRequestSchema),
})
export type UpdateAttributeGroupRequest = z.infer<typeof UpdateAttributeGroupRequestSchema>
