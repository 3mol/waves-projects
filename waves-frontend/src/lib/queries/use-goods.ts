import { useQuery } from "@tanstack/react-query"
import { getGoods, listGoods, listCategories } from "@/lib/api/goods"

export function useGoodsList(page: number, size: number) {
  return useQuery({
    queryKey: ["goods", "list", { page, size }],
    queryFn: () => listGoods(page, size),
  })
}

export function useGoods(id: number | string | undefined) {
  return useQuery({
    queryKey: ["goods", "detail", id],
    queryFn: () => getGoods(id as number | string),
    enabled: id !== undefined,
  })
}

export function useCategoryList(page: number, size: number) {
  return useQuery({
    queryKey: ["category", "list", { page, size }],
    queryFn: () => listCategories(page, size),
  })
}
