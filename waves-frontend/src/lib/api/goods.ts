import { apiGet } from "./client"
import { GoodsListSchema, GoodsResponseSchema, type GoodsResponse } from "@/lib/schemas/goods"

export function listGoods(): Promise<GoodsResponse[]> {
  return apiGet("/goods", GoodsListSchema)
}

export function getGoods(id: number | string): Promise<GoodsResponse> {
  return apiGet(`/goods/${id}`, GoodsResponseSchema)
}
