import { apiGet } from "./client"
import {
  GoodsListSchema,
  GoodsResponseSchema,
  CategoryListSchema,
  type GoodsResponse,
  type CategoryResponse,
} from "@/lib/schemas/goods"

export function listGoods(): Promise<GoodsResponse[]> {
  return apiGet("/goods", GoodsListSchema)
}

export function getGoods(id: number | string): Promise<GoodsResponse> {
  return apiGet(`/goods/${id}`, GoodsResponseSchema)
}

export function listCategories(): Promise<CategoryResponse[]> {
  return apiGet("/category", CategoryListSchema)
}
