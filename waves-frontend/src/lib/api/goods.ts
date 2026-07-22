import type { Page } from "@/lib/schemas/common"
import {
  AttributeDefPageSchema,
  type AttributeDefResponse,
  AttributeDefResponseSchema,
  AttributeGroupPageSchema,
  type AttributeGroupResponse,
  AttributeGroupResponseSchema,
  CategoryPageSchema,
  type CategoryResponse,
  CategoryResponseSchema,
  GoodsPageSchema,
  type GoodsResponse,
  GoodsResponseSchema,
  SkuPageSchema,
  type SkuResponse,
  SkuResponseSchema,
  type SpuDetailResponse,
  SpuDetailResponseSchema,
  SpuPageSchema,
  type SpuResponse,
  SpuResponseSchema,
  type UpdateAttributeDefRequest,
  type UpdateAttributeGroupRequest,
  type UpdateSkuRequest,
  type UpdateSpuRequest,
} from "@/lib/schemas/goods"
import { apiGet, apiPost, apiPut } from "./client"

export function listGoods(page = 0, size = 20): Promise<Page<GoodsResponse>> {
  return apiGet(`/goods?page=${page}&size=${size}`, GoodsPageSchema)
}

export function getGoods(id: number | string): Promise<GoodsResponse> {
  return apiGet(`/goods/${id}`, GoodsResponseSchema)
}

export function listCategories(page = 0, size = 20): Promise<Page<CategoryResponse>> {
  return apiGet(`/category?page=${page}&size=${size}`, CategoryPageSchema)
}

export function updateCategoryByCode(
  code: string,
  body: { name: string },
): Promise<CategoryResponse> {
  return apiPut(`/category/code/${code}`, CategoryResponseSchema, body)
}

export function createCategory(body: {
  code: string
  name: string
}): Promise<CategoryResponse> {
  return apiPost("/category", CategoryResponseSchema, body)
}

// SPU
export function listSpus(page = 0, size = 20): Promise<Page<SpuResponse>> {
  return apiGet(`/spu?page=${page}&size=${size}`, SpuPageSchema)
}

export function getSpuByCode(code: string): Promise<SpuResponse> {
  return apiGet(`/spu/code/${code}`, SpuResponseSchema)
}

export function getSpuById(id: number | string): Promise<SpuDetailResponse> {
  return apiGet(`/spu/${id}`, SpuDetailResponseSchema)
}

export function updateSpuByCode(code: string, body: UpdateSpuRequest): Promise<SpuResponse> {
  return apiPut(`/spu/code/${code}`, SpuResponseSchema, body)
}

export function createSpu(body: {
  spuCode: string
  name: string
  description?: string
  categoryCode: string
  brand: string
  images?: string
  attributeGroupCodes?: string[]
  extraAttributeCodes?: string[]
}): Promise<SpuResponse> {
  return apiPost("/spu", SpuResponseSchema, body)
}

// SKU
export function listSkus(page = 0, size = 20): Promise<Page<SkuResponse>> {
  return apiGet(`/sku/page?page=${page}&size=${size}`, SkuPageSchema)
}

export function getSkuByCode(code: string): Promise<SkuResponse> {
  return apiGet(`/sku/code/${code}`, SkuResponseSchema)
}

export function updateSkuByCode(code: string, body: UpdateSkuRequest): Promise<SkuResponse> {
  return apiPut(`/sku/code/${code}`, SkuResponseSchema, body)
}

export function createSingleSku(body: {
  spuCode: string
  skuCode: string
  name: string
  price: number
  attributes?: { code: string; value: string }[]
}): Promise<SkuResponse> {
  return apiPost("/sku/single", SkuResponseSchema, body)
}

// AttributeDef
export function listAttributeDefs(page = 0, size = 20): Promise<Page<AttributeDefResponse>> {
  return apiGet(`/attr-def?page=${page}&size=${size}`, AttributeDefPageSchema)
}

export function getAttributeDefByCode(code: string): Promise<AttributeDefResponse> {
  return apiGet(`/attr-def/code/${code}`, AttributeDefResponseSchema)
}

export function updateAttributeDefByCode(
  code: string,
  body: UpdateAttributeDefRequest,
): Promise<AttributeDefResponse> {
  return apiPut(`/attr-def/code/${code}`, AttributeDefResponseSchema, body)
}

export function createAttributeDef(body: {
  code: string
  name: string
  valueType?: "TEXT" | "NUMBER" | "ENUM"
  unit?: string
  options?: string[]
}): Promise<AttributeDefResponse> {
  return apiPost("/attr-def", AttributeDefResponseSchema, body)
}

// AttributeGroup
export function listAttributeGroups(page = 0, size = 20): Promise<Page<AttributeGroupResponse>> {
  return apiGet(`/attr-group?page=${page}&size=${size}`, AttributeGroupPageSchema)
}

export function getAttributeGroupByCode(code: string): Promise<AttributeGroupResponse> {
  return apiGet(`/attr-group/code/${code}`, AttributeGroupResponseSchema)
}

export function updateAttributeGroupByCode(
  code: string,
  body: UpdateAttributeGroupRequest,
): Promise<AttributeGroupResponse> {
  return apiPut(`/attr-group/code/${code}`, AttributeGroupResponseSchema, body)
}

export function createAttributeGroup(body: {
  groupCode: string
  name: string
  items?: { attributeCode: string; required: boolean }[]
}): Promise<AttributeGroupResponse> {
  return apiPost("/attr-group", AttributeGroupResponseSchema, body)
}
