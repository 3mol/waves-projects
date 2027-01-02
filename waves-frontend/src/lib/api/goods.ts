import type { Page, SalesStatus } from "@/lib/schemas/common"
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
  type CreateBundleSkuRequest,
  type CreateGoodsRequest,
  GoodsListSchema,
  GoodsPageSchema,
  type GoodsResponse,
  GoodsResponseSchema,
  SkuListSchema,
  SkuPageSchema,
  type SkuResponse,
  SkuResponseSchema,
  SkuSummaryListSchema,
  type SkuSummaryResponse,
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

export interface GoodsListFilters {
  shopCode?: string
  salesPlatform?: string
  salesStatus?: SalesStatus
}

export function listGoods(
  page = 0,
  size = 20,
  filters?: GoodsListFilters,
): Promise<Page<GoodsResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.shopCode?.trim()) qs.set("shopCode", filters.shopCode.trim())
  if (filters?.salesPlatform?.trim()) qs.set("salesPlatform", filters.salesPlatform.trim())
  if (filters?.salesStatus) qs.set("salesStatus", filters.salesStatus)
  return apiGet(`/goods?${qs.toString()}`, GoodsPageSchema)
}

export function listOnSaleGoods(): Promise<GoodsResponse[]> {
  return apiGet("/goods/on-sale", GoodsListSchema)
}

export function listGoodsByShop(
  shopCode: string,
  salesStatus?: SalesStatus,
): Promise<GoodsResponse[]> {
  const qs = salesStatus ? `?salesStatus=${encodeURIComponent(salesStatus)}` : ""
  return apiGet(`/goods/by-shop/${encodeURIComponent(shopCode)}${qs}`, GoodsListSchema)
}

export function getGoodsByShopAndPlatformSku(
  shopCode: string,
  platformSku: string,
): Promise<GoodsResponse> {
  return apiGet(
    `/goods/by-shop/${encodeURIComponent(shopCode)}/platform-sku/${encodeURIComponent(platformSku)}`,
    GoodsResponseSchema,
  )
}

export function getGoods(id: number | string): Promise<GoodsResponse> {
  return apiGet(`/goods/${id}`, GoodsResponseSchema)
}

export function createGoods(body: CreateGoodsRequest): Promise<GoodsResponse> {
  return apiPost("/goods", GoodsResponseSchema, body)
}

export function updateGoodsStatus(
  id: number | string,
  salesStatus: SalesStatus,
): Promise<GoodsResponse> {
  return apiPut(`/goods/${id}/status`, GoodsResponseSchema, { salesStatus })
}

export function linkGoodsSku(id: number | string, relatedSkuCode: string): Promise<GoodsResponse> {
  return apiPut(`/goods/${id}/link-sku`, GoodsResponseSchema, { relatedSkuCode })
}

export function bindGoodsShop(id: number | string, shopCode: string): Promise<GoodsResponse> {
  return apiPut(`/goods/${id}/bind-shop`, GoodsResponseSchema, { shopCode })
}

export function listGoodsBySku(skuCode: string): Promise<GoodsResponse[]> {
  return apiGet(`/goods/by-sku/${encodeURIComponent(skuCode)}`, GoodsListSchema)
}

export function listCategories(page = 0, size = 20): Promise<Page<CategoryResponse>> {
  return apiGet(`/category?page=${page}&size=${size}`, CategoryPageSchema)
}

export function updateCategoryByCode(
  code: string,
  body: { name: string },
): Promise<CategoryResponse> {
  return apiPut(`/category/code/${encodeURIComponent(code)}`, CategoryResponseSchema, body)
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
  return apiGet(`/spu/code/${encodeURIComponent(code)}`, SpuResponseSchema)
}

export function getSpuById(id: number | string): Promise<SpuDetailResponse> {
  return apiGet(`/spu/${id}`, SpuDetailResponseSchema)
}

export function updateSpuByCode(code: string, body: UpdateSpuRequest): Promise<SpuResponse> {
  return apiPut(`/spu/code/${encodeURIComponent(code)}`, SpuResponseSchema, body)
}

export function updateSpuStatus(id: number | string, status: number): Promise<SpuResponse> {
  return apiPut(`/spu/${id}/status`, SpuResponseSchema, { status })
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
export function listAllSkus(): Promise<SkuResponse[]> {
  return apiGet("/sku", SkuListSchema)
}

export function listSkus(page = 0, size = 20): Promise<Page<SkuResponse>> {
  return apiGet(`/sku/page?page=${page}&size=${size}`, SkuPageSchema)
}

export function listSkusBySpu(spuCode: string): Promise<SkuSummaryResponse[]> {
  return apiGet(`/sku/by-spu/${encodeURIComponent(spuCode)}`, SkuSummaryListSchema)
}

export function listSkuDetailsBySpu(spuCode: string): Promise<SkuResponse[]> {
  return apiGet(`/sku/by-spu/${encodeURIComponent(spuCode)}/details`, SkuListSchema)
}

export function getSkuByCode(code: string): Promise<SkuResponse> {
  return apiGet(`/sku/code/${encodeURIComponent(code)}`, SkuResponseSchema)
}

export function updateSkuByCode(code: string, body: UpdateSkuRequest): Promise<SkuResponse> {
  return apiPut(`/sku/code/${encodeURIComponent(code)}`, SkuResponseSchema, body)
}

export function updateSkuPrice(id: number | string, price: number): Promise<SkuResponse> {
  return apiPut(`/sku/${id}/price`, SkuResponseSchema, { price })
}

export function createSingleSku(body: {
  spuCode: string
  skuCode: string
  name: string
  price: number
  attributes?: { code: string; value: string }[]
  images?: string
}): Promise<SkuResponse> {
  return apiPost("/sku/single", SkuResponseSchema, body)
}

export function createBundleSku(body: CreateBundleSkuRequest): Promise<SkuResponse> {
  return apiPost("/sku/bundle", SkuResponseSchema, body)
}

// AttributeDef
export function listAttributeDefs(page = 0, size = 20): Promise<Page<AttributeDefResponse>> {
  return apiGet(`/attr-def?page=${page}&size=${size}`, AttributeDefPageSchema)
}

export function getAttributeDefByCode(code: string): Promise<AttributeDefResponse> {
  return apiGet(`/attr-def/code/${encodeURIComponent(code)}`, AttributeDefResponseSchema)
}

export function updateAttributeDefByCode(
  code: string,
  body: UpdateAttributeDefRequest,
): Promise<AttributeDefResponse> {
  return apiPut(`/attr-def/code/${encodeURIComponent(code)}`, AttributeDefResponseSchema, body)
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
  return apiGet(`/attr-group/code/${encodeURIComponent(code)}`, AttributeGroupResponseSchema)
}

export function updateAttributeGroupByCode(
  code: string,
  body: UpdateAttributeGroupRequest,
): Promise<AttributeGroupResponse> {
  return apiPut(`/attr-group/code/${encodeURIComponent(code)}`, AttributeGroupResponseSchema, body)
}

export function createAttributeGroup(body: {
  groupCode: string
  name: string
  items?: { attributeCode: string; required: boolean }[]
}): Promise<AttributeGroupResponse> {
  return apiPost("/attr-group", AttributeGroupResponseSchema, body)
}
