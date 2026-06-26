import { useQuery } from "@tanstack/react-query"
import { getGoods, listGoods, listCategories } from "@/lib/api/goods"

export function useGoodsList() {
  return useQuery({
    queryKey: ["goods", "list"],
    queryFn: listGoods,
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
  return useQuery({
    queryKey: ["category", "list"],
    queryFn: listCategories,
  })
}
