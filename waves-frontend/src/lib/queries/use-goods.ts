import {
  getAttributeDefByCode,
  getAttributeGroupByCode,
  getGoods,
  getSkuByCode,
  getSpuByCode,
  getSpuById,
  listAttributeDefs,
  listAttributeGroups,
  listCategories,
  listGoods,
  listSkus,
  listSpus,
} from "@/lib/api/goods"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useGoodsList() {
  return usePagedQuery({
    queryKey: "goods",
    fetcher: (page, size) => listGoods(page, size),
  })
}

export function useGoods(id: number | string | undefined) {
  return useQuery({
    queryKey: ["goods", "detail", id],
    queryFn: () => getGoods(id as number | string),
    enabled: id !== undefined,
  })
}

export function useCategoryList() {
  return usePagedQuery({
    queryKey: "category",
    fetcher: (page, size) => listCategories(page, size),
  })
}

export function useSpuList() {
  return usePagedQuery({
    queryKey: "spu",
    fetcher: (page, size) => listSpus(page, size),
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

export function useAttributeGroup(code: string | undefined) {
  return useQuery({
    queryKey: ["attr-group", "detail", code],
    queryFn: () => getAttributeGroupByCode(code as string),
    enabled: !!code,
  })
}
