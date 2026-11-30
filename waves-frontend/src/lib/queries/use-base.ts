import {
  listActiveShops,
  listDictItems,
  listDictOptions,
  listDictTypes,
  listShops,
} from "@/lib/api/base"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useDictTypeList(params?: { status?: number; keyword?: string }) {
  const key =
    params?.status !== undefined || params?.keyword
      ? (["base-dict-types", params] as const)
      : (["base-dict-types"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listDictTypes(page, size, params),
  })
}

export function useDictItems(typeCode: string | null, status?: number) {
  return useQuery({
    queryKey: ["base-dict-items", typeCode, status ?? "all"],
    queryFn: () => listDictItems(typeCode as string, status),
    enabled: Boolean(typeCode),
  })
}

export function useDictOptions(typeCode: string, enabled = true) {
  return useQuery({
    queryKey: ["base-dict-options", typeCode],
    queryFn: () => listDictOptions(typeCode),
    enabled: enabled && Boolean(typeCode),
  })
}

export function useShopList(params?: {
  salesPlatform?: string
  status?: number
  keyword?: string
}) {
  const key =
    params?.salesPlatform || params?.status !== undefined || params?.keyword
      ? (["base-shops", params] as const)
      : (["base-shops"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listShops(page, size, params),
  })
}

export function useActiveShops(enabled = true) {
  return useQuery({
    queryKey: ["base-shops", "active"],
    queryFn: () => listActiveShops(),
    enabled,
  })
}
