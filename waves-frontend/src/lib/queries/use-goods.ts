import {
  type GoodsListFilters,
  getAttributeDefByCode,
  getAttributeGroupByCode,
  getGoods,
  getSkuByCode,
  getSpuByCode,
  getSpuById,
  listAllSkus,
  listAttributeDefs,
  listAttributeGroups,
  listCategories,
  listGoods,
  listGoodsByShop,
  listGoodsBySku,
  listOnSaleGoods,
  listSkuDetailsBySpu,
  listSkus,
  listSkusBySpu,
  listSpus,
} from "@/lib/api/goods"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { SalesStatus } from "@/lib/schemas/common"
import { useQuery } from "@tanstack/react-query"

export function useGoodsList(filters?: GoodsListFilters) {
  return usePagedQuery({
    queryKey: ["goods", "list", filters ?? {}],
    fetcher: (page, size) => listGoods(page, size, filters),
  })
}

export function useGoodsByShop(
  shopCode: string | undefined,
  salesStatus?: SalesStatus,
  enabled = true,
) {
  return useQuery({
    queryKey: ["goods", "by-shop", shopCode, salesStatus ?? null],
    queryFn: () => listGoodsByShop(shopCode as string, salesStatus),
    enabled: enabled && Boolean(shopCode?.trim()),
  })
}

export function useGoods(id: number | string | undefined) {
  return useQuery({
    queryKey: ["goods", "detail", id],
    queryFn: () => getGoods(id as number | string),
    enabled: id !== undefined,
  })
}

export function useGoodsBySku(skuCode: string | undefined) {
  return useQuery({
    queryKey: ["goods", "by-sku", skuCode],
    queryFn: () => listGoodsBySku(skuCode as string),
    enabled: !!skuCode,
  })
}

export function useOnSaleGoods(enabled = true) {
  return useQuery({
    queryKey: ["goods", "on-sale"],
    queryFn: () => listOnSaleGoods(),
    enabled,
  })
}

export function useCategoryList() {
  return usePagedQuery({
    queryKey: "category",
    fetcher: (page, size) => listCategories(page, size),
  })
}

export function useCategoryOptions() {
  return useQuery({
    queryKey: ["category", "options"],
    queryFn: () => listCategories(0, 200),
    select: (p) => p.content,
  })
}

export function useSpuList() {
  return usePagedQuery({
    queryKey: "spu",
    fetcher: (page, size) => listSpus(page, size),
  })
}

export function useSpuOptions() {
  return useQuery({
    queryKey: ["spu", "options"],
    queryFn: () => listSpus(0, 200),
    select: (p) => p.content,
  })
}

export function useSpu(code: string | undefined) {
  return useQuery({
    queryKey: ["spu", "detail", code],
    queryFn: () => getSpuByCode(code as string),
    enabled: !!code,
  })
}

export function useSpuDetail(id: number | string | undefined) {
  return useQuery({
    queryKey: ["spu", "detail-id", id],
    queryFn: () => getSpuById(id as number | string),
    enabled: id !== undefined,
  })
}

export function useSkuList() {
  return usePagedQuery({
    queryKey: "sku",
    fetcher: (page, size) => listSkus(page, size),
  })
}

export function useAllSkus() {
  return useQuery({
    queryKey: ["sku", "all"],
    queryFn: () => listAllSkus(),
  })
}

export function useSkusBySpu(spuCode: string | undefined) {
  return useQuery({
    queryKey: ["sku", "by-spu", spuCode],
    queryFn: () => listSkusBySpu(spuCode as string),
    enabled: !!spuCode,
  })
}

export function useSkuDetailsBySpu(spuCode: string | undefined) {
  return useQuery({
    queryKey: ["sku", "details-by-spu", spuCode],
    queryFn: () => listSkuDetailsBySpu(spuCode as string),
    enabled: !!spuCode,
  })
}

export function useSku(code: string | undefined) {
  return useQuery({
    queryKey: ["sku", "detail", code],
    queryFn: () => getSkuByCode(code as string),
    enabled: !!code,
  })
}

export function useAttributeDefList() {
  return usePagedQuery({
    queryKey: "attr-def",
    fetcher: (page, size) => listAttributeDefs(page, size),
  })
}

export function useAttributeDefOptions() {
  return useQuery({
    queryKey: ["attr-def", "options"],
    queryFn: () => listAttributeDefs(0, 200),
    select: (p) => p.content,
  })
}

export function useAttributeDef(code: string | undefined) {
  return useQuery({
    queryKey: ["attr-def", "detail", code],
    queryFn: () => getAttributeDefByCode(code as string),
    enabled: !!code,
  })
}

export function useAttributeGroupList() {
  return usePagedQuery({
    queryKey: "attr-group",
    fetcher: (page, size) => listAttributeGroups(page, size),
  })
}

export function useAttributeGroupOptions() {
  return useQuery({
    queryKey: ["attr-group", "options"],
    queryFn: () => listAttributeGroups(0, 200),
    select: (p) => p.content,
  })
}

export function useAttributeGroup(code: string | undefined) {
  return useQuery({
    queryKey: ["attr-group", "detail", code],
    queryFn: () => getAttributeGroupByCode(code as string),
    enabled: !!code,
  })
}
