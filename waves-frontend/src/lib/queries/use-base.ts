import {
  listActiveShops,
  listDictItems,
  listDictOptions,
  listDictTypes,
  listExchangeRates,
  listShops,
  resolveExchangeRate,
} from "@/lib/api/base"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQueries, useQuery } from "@tanstack/react-query"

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

export function useExchangeRateList(params?: {
  fromCurrency?: string
  toCurrency?: string
  status?: number
}) {
  const key =
    params?.fromCurrency || params?.toCurrency || params?.status !== undefined
      ? (["base-exchange-rates", params] as const)
      : (["base-exchange-rates"] as const)
  return usePagedQuery({
    queryKey: key,
    fetcher: (page, size) => listExchangeRates(page, size, params),
  })
}

export function useResolveExchangeRate(from: string, to = "CNY", asOf?: string, enabled = true) {
  return useQuery({
    queryKey: ["base-exchange-rates", "resolve", from, to, asOf ?? ""],
    queryFn: () => resolveExchangeRate(from, to, asOf),
    enabled: enabled && Boolean(from.trim()) && Boolean(to.trim()),
  })
}

export interface ResolvedCurrencyRateItem {
  fromCurrency: string
  toCurrency: string
  rate: number | null
  effectiveDate: string | null
  triangulated: boolean
  isLoading: boolean
  error: string | null
}

export async function resolveCurrencyRateWithFallback(
  fromCurrency: string,
  toCurrency: string,
): Promise<{ rate: number; effectiveDate: string | null; triangulated: boolean }> {
  const from = fromCurrency.trim().toUpperCase()
  const to = toCurrency.trim().toUpperCase()
  if (from === to) {
    return { rate: 1, effectiveDate: null, triangulated: false }
  }
  try {
    const direct = await resolveExchangeRate(from, to)
    const numeric = Number(direct.rate)
    if (!Number.isFinite(numeric) || numeric <= 0) {
      throw new Error(`无效汇率: ${from} -> ${to}`)
    }
    return { rate: numeric, effectiveDate: direct.effectiveDate, triangulated: false }
  } catch (directError) {
    if (from === "CNY" || to === "CNY") {
      throw directError
    }
    const [fromToCny, cnyToTarget] = await Promise.all([
      resolveExchangeRate(from, "CNY"),
      resolveExchangeRate("CNY", to),
    ])
    const r1 = Number(fromToCny.rate)
    const r2 = Number(cnyToTarget.rate)
    if (!Number.isFinite(r1) || r1 <= 0 || !Number.isFinite(r2) || r2 <= 0) {
      throw directError
    }
    const effectiveDate = [fromToCny.effectiveDate, cnyToTarget.effectiveDate].sort()[0] ?? null
    return {
      rate: Number((r1 * r2).toFixed(6)),
      effectiveDate,
      triangulated: true,
    }
  }
}

export function useResolvedExchangeRates(
  fromCurrency: string,
  targetCurrencies: string[],
  enabled = true,
): {
  items: ResolvedCurrencyRateItem[]
  rateByCurrency: Record<string, number>
  isLoading: boolean
} {
  const normalizedFrom = fromCurrency.trim().toUpperCase()
  const normalizedTargets = Array.from(
    new Set(targetCurrencies.map((c) => c.trim().toUpperCase()).filter((c) => c.length > 0)),
  )

  const results = useQueries({
    queries: normalizedTargets.map((to) => ({
      queryKey: ["base-exchange-rates", "resolve-with-fallback", normalizedFrom, to],
      queryFn: () => resolveCurrencyRateWithFallback(normalizedFrom, to),
      enabled: enabled && normalizedFrom.length > 0 && to.length > 0,
      staleTime: 5 * 60 * 1000,
      retry: false,
    })),
  })

  const items: ResolvedCurrencyRateItem[] = normalizedTargets.map((to, idx) => {
    const q = results[idx]
    const errMsg = q?.error ? (q.error instanceof Error ? q.error.message : String(q.error)) : null
    return {
      fromCurrency: normalizedFrom,
      toCurrency: to,
      rate: q?.data?.rate ?? null,
      effectiveDate: q?.data?.effectiveDate ?? null,
      triangulated: q?.data?.triangulated ?? false,
      isLoading: Boolean(q?.isLoading),
      error: errMsg,
    }
  })

  const rateByCurrency: Record<string, number> = {}
  for (const item of items) {
    if (item.rate != null && Number.isFinite(item.rate) && item.rate > 0) {
      rateByCurrency[item.toCurrency] = item.rate
    }
  }

  return {
    items,
    rateByCurrency,
    isLoading: results.some((r) => r.isLoading),
  }
}
