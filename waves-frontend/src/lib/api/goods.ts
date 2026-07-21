import { apiGet, apiPut } from "./client"
import type { Page } from "@/lib/schemas/common"
import {
  GoodsPageSchema,
  GoodsResponseSchema,
  CategoryPageSchema,
  CategoryResponseSchema,
  type GoodsResponse,
  type CategoryResponse,
} from "@/lib/schemas/goods"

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
