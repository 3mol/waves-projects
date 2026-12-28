import {
  type CreateDictItemRequest,
  type CreateDictTypeRequest,
  type CreateExchangeRateRequest,
  type CreateShopRequest,
  type DictItemResponse,
  DictItemResponseSchema,
  type DictOptionResponse,
  DictOptionResponseSchema,
  DictTypePageSchema,
  type DictTypeResponse,
  DictTypeResponseSchema,
  type DictValidationResponse,
  DictValidationResponseSchema,
  ExchangeRatePageSchema,
  type ExchangeRateResponse,
  ExchangeRateResponseSchema,
  type ResolvedExchangeRateResponse,
  ResolvedExchangeRateResponseSchema,
  ShopPageSchema,
  type ShopResponse,
  ShopResponseSchema,
  type ShopSecretConfig,
  type UpdateDictItemRequest,
  type UpdateDictTypeRequest,
  type UpdateExchangeRateRequest,
  type UpdateShopRequest,
} from "@/lib/schemas/base"
import type { Page } from "@/lib/schemas/common"
import { z } from "zod"
import { apiGet, apiPost, apiPut } from "./client"

export function listDictTypes(
  page = 0,
  size = 20,
  params?: { status?: number; keyword?: string },
): Promise<Page<DictTypeResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.status !== undefined) qs.set("status", String(params.status))
  if (params?.keyword?.trim()) qs.set("keyword", params.keyword.trim())
  return apiGet(`/base/dicts/types?${qs}`, DictTypePageSchema)
}

export function getDictType(code: string): Promise<DictTypeResponse> {
  return apiGet(`/base/dicts/types/${encodeURIComponent(code)}`, DictTypeResponseSchema)
}

export function createDictType(body: CreateDictTypeRequest): Promise<DictTypeResponse> {
  return apiPost("/base/dicts/types", DictTypeResponseSchema, body)
}

export function updateDictType(
  code: string,
  body: UpdateDictTypeRequest,
): Promise<DictTypeResponse> {
  return apiPut(`/base/dicts/types/${encodeURIComponent(code)}`, DictTypeResponseSchema, body)
}

export function listDictItems(typeCode: string, status?: number): Promise<DictItemResponse[]> {
  const qs = new URLSearchParams()
  if (status !== undefined) qs.set("status", String(status))
  const suffix = qs.size > 0 ? `?${qs}` : ""
  return apiGet(
    `/base/dicts/${encodeURIComponent(typeCode)}/items${suffix}`,
    z.array(DictItemResponseSchema),
  )
}

export function createDictItem(
  typeCode: string,
  body: CreateDictItemRequest,
): Promise<DictItemResponse> {
  return apiPost(`/base/dicts/${encodeURIComponent(typeCode)}/items`, DictItemResponseSchema, body)
}

export function updateDictItem(
  typeCode: string,
  itemCode: string,
  body: UpdateDictItemRequest,
): Promise<DictItemResponse> {
  return apiPut(
    `/base/dicts/${encodeURIComponent(typeCode)}/items/${encodeURIComponent(itemCode)}`,
    DictItemResponseSchema,
    body,
  )
}

export function listDictOptions(typeCode: string): Promise<DictOptionResponse[]> {
  return apiGet(
    `/base/dicts/${encodeURIComponent(typeCode)}/options`,
    z.array(DictOptionResponseSchema),
  )
}

export function validateDictCodes(
  typeCode: string,
  codes: string[],
): Promise<DictValidationResponse> {
  const qs = new URLSearchParams({ codes: codes.join(",") })
  return apiGet(
    `/base/dicts/${encodeURIComponent(typeCode)}/validate?${qs}`,
    DictValidationResponseSchema,
  )
}

export function listShops(
  page = 0,
  size = 20,
  params?: { salesPlatform?: string; status?: number; keyword?: string },
): Promise<Page<ShopResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.salesPlatform) qs.set("salesPlatform", params.salesPlatform)
  if (params?.status !== undefined) qs.set("status", String(params.status))
  if (params?.keyword?.trim()) qs.set("keyword", params.keyword.trim())
  return apiGet(`/base/shops?${qs}`, ShopPageSchema)
}

export function listActiveShops(): Promise<ShopResponse[]> {
  return apiGet("/base/shops/active", z.array(ShopResponseSchema))
}

export function getShopByCode(shopCode: string): Promise<ShopResponse> {
  return apiGet(`/base/shops/${encodeURIComponent(shopCode)}`, ShopResponseSchema)
}

export function createShop(body: CreateShopRequest): Promise<ShopResponse> {
  return apiPost("/base/shops", ShopResponseSchema, body)
}

export function updateShop(shopCode: string, body: UpdateShopRequest): Promise<ShopResponse> {
  return apiPut(`/base/shops/${encodeURIComponent(shopCode)}`, ShopResponseSchema, body)
}

export function updateShopSecretConfig(
  shopCode: string,
  body: ShopSecretConfig,
): Promise<ShopResponse> {
  return apiPut(
    `/base/shops/${encodeURIComponent(shopCode)}/secret-config`,
    ShopResponseSchema,
    body,
  )
}

export function listExchangeRates(
  page = 0,
  size = 20,
  params?: { fromCurrency?: string; toCurrency?: string; status?: number },
): Promise<Page<ExchangeRateResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (params?.fromCurrency?.trim()) qs.set("fromCurrency", params.fromCurrency.trim())
  if (params?.toCurrency?.trim()) qs.set("toCurrency", params.toCurrency.trim())
  if (params?.status !== undefined) qs.set("status", String(params.status))
  return apiGet(`/base/exchange-rates?${qs}`, ExchangeRatePageSchema)
}

export function resolveExchangeRate(
  from: string,
  to = "CNY",
  asOf?: string,
): Promise<ResolvedExchangeRateResponse> {
  const qs = new URLSearchParams({ from, to })
  if (asOf?.trim()) qs.set("asOf", asOf.trim())
  return apiGet(`/base/exchange-rates/resolve?${qs}`, ResolvedExchangeRateResponseSchema)
}

export function createExchangeRate(body: CreateExchangeRateRequest): Promise<ExchangeRateResponse> {
  return apiPost("/base/exchange-rates", ExchangeRateResponseSchema, body)
}

export function updateExchangeRate(
  id: number,
  body: UpdateExchangeRateRequest,
): Promise<ExchangeRateResponse> {
  return apiPut(`/base/exchange-rates/${id}`, ExchangeRateResponseSchema, body)
}
