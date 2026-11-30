import {
  type CreateDictItemRequest,
  type CreateDictTypeRequest,
  type DictItemResponse,
  DictItemResponseSchema,
  type DictOptionResponse,
  DictOptionResponseSchema,
  DictTypePageSchema,
  type DictTypeResponse,
  DictTypeResponseSchema,
  type DictValidationResponse,
  DictValidationResponseSchema,
  type UpdateDictItemRequest,
  type UpdateDictTypeRequest,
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
