import type { Page } from "@/lib/schemas/common"
import {
  type CreateSourcingJobRequest,
  type SourcingDraftDetailResponse,
  SourcingDraftDetailResponseSchema,
  SourcingDraftPageSchema,
  type SourcingDraftStatus,
  type SourcingDraftSummaryResponse,
  type SourcingImportResponse,
  SourcingImportResponseSchema,
  SourcingJobPageSchema,
  type SourcingJobResponse,
  SourcingJobResponseSchema,
  type SourcingJobStatus,
  type SourcingProvidersResponse,
  SourcingProvidersResponseSchema,
  type UpdateSourcingDraftRequest,
} from "@/lib/schemas/sourcing"
import { apiGet, apiPost, apiPut } from "./client"

export interface SourcingJobFilters {
  status?: SourcingJobStatus
  provider?: string
}

export interface SourcingDraftFilters {
  draftStatus?: SourcingDraftStatus
  keyword?: string
  sourceOfferId?: string
  jobCode?: string
}

export function getSourcingProviders(): Promise<SourcingProvidersResponse> {
  return apiGet("/goods/sourcing/providers", SourcingProvidersResponseSchema)
}

export function createSourcingJob(body: CreateSourcingJobRequest): Promise<SourcingJobResponse> {
  return apiPost("/goods/sourcing/jobs", SourcingJobResponseSchema, body)
}

export function listSourcingJobs(
  page = 0,
  size = 10,
  filters?: SourcingJobFilters,
): Promise<Page<SourcingJobResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.status) qs.set("status", filters.status)
  if (filters?.provider?.trim()) qs.set("provider", filters.provider.trim())
  return apiGet(`/goods/sourcing/jobs?${qs.toString()}`, SourcingJobPageSchema)
}

export function getSourcingJob(jobCode: string): Promise<SourcingJobResponse> {
  return apiGet(`/goods/sourcing/jobs/${encodeURIComponent(jobCode)}`, SourcingJobResponseSchema)
}

export function syncSourcingJob(jobCode: string): Promise<SourcingJobResponse> {
  return apiPost(
    `/goods/sourcing/jobs/${encodeURIComponent(jobCode)}/sync`,
    SourcingJobResponseSchema,
  )
}

export function listSourcingDrafts(
  page = 0,
  size = 20,
  filters?: SourcingDraftFilters,
): Promise<Page<SourcingDraftSummaryResponse>> {
  const qs = new URLSearchParams({ page: String(page), size: String(size) })
  if (filters?.draftStatus) qs.set("draftStatus", filters.draftStatus)
  if (filters?.keyword?.trim()) qs.set("keyword", filters.keyword.trim())
  if (filters?.sourceOfferId?.trim()) qs.set("sourceOfferId", filters.sourceOfferId.trim())
  if (filters?.jobCode?.trim()) qs.set("jobCode", filters.jobCode.trim())
  return apiGet(`/goods/sourcing/drafts?${qs.toString()}`, SourcingDraftPageSchema)
}

export function getSourcingDraft(draftCode: string): Promise<SourcingDraftDetailResponse> {
  return apiGet(
    `/goods/sourcing/drafts/${encodeURIComponent(draftCode)}`,
    SourcingDraftDetailResponseSchema,
  )
}

export function updateSourcingDraft(
  draftCode: string,
  body: UpdateSourcingDraftRequest,
): Promise<SourcingDraftDetailResponse> {
  return apiPut(
    `/goods/sourcing/drafts/${encodeURIComponent(draftCode)}`,
    SourcingDraftDetailResponseSchema,
    body,
  )
}

export function retrySourcingDraftMedia(
  draftCode: string,
  mediaUploader?: string,
): Promise<SourcingDraftDetailResponse> {
  const qs = mediaUploader ? `?mediaUploader=${encodeURIComponent(mediaUploader)}` : ""
  return apiPost(
    `/goods/sourcing/drafts/${encodeURIComponent(draftCode)}/retry-media${qs}`,
    SourcingDraftDetailResponseSchema,
  )
}

export function importSourcingDraft(draftCode: string): Promise<SourcingImportResponse> {
  return apiPost(
    `/goods/sourcing/drafts/${encodeURIComponent(draftCode)}/import`,
    SourcingImportResponseSchema,
  )
}

export function ignoreSourcingDraft(
  draftCode: string,
  restore = false,
): Promise<SourcingDraftDetailResponse> {
  return apiPost(
    `/goods/sourcing/drafts/${encodeURIComponent(draftCode)}/ignore?restore=${restore ? "true" : "false"}`,
    SourcingDraftDetailResponseSchema,
  )
}
