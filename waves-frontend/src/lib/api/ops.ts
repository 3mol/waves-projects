import { apiGet, apiPost } from "@/lib/api/client"
import { type Page, pageSchema } from "@/lib/schemas/common"
import {
  type DeadLetterRecord,
  DeadLetterRecordSchema,
  type DltReplayBatchResult,
  DltReplayBatchResultSchema,
  type DltStatus,
  type OpsEventsCatalog,
  OpsEventsCatalogSchema,
  type OutboxRecord,
  OutboxRecordSchema,
  type OutboxStatus,
} from "@/lib/schemas/ops"

export interface ListOpsParams<TStatus extends string> {
  status?: TStatus
  topic?: string
  page: number
  size: number
}

export function getOpsEventsCatalog(): Promise<OpsEventsCatalog> {
  return apiGet("/ops/events/catalog", OpsEventsCatalogSchema)
}

export function listDltEvents(
  service: string,
  params: ListOpsParams<DltStatus>,
): Promise<Page<DeadLetterRecord>> {
  const qs = new URLSearchParams({
    page: String(params.page),
    size: String(params.size),
  })
  if (params.status) {
    qs.set("status", params.status)
  }
  const trimmedTopic = params.topic?.trim()
  if (trimmedTopic) {
    qs.set("topic", trimmedTopic)
  }
  return apiGet(
    `/ops/${encodeURIComponent(service)}/dlt?${qs.toString()}`,
    pageSchema(DeadLetterRecordSchema),
  )
}

export function getDltEvent(service: string, id: number): Promise<DeadLetterRecord> {
  return apiGet(`/ops/${encodeURIComponent(service)}/dlt/${id}`, DeadLetterRecordSchema)
}

export function replayDltEvent(service: string, id: number): Promise<DeadLetterRecord> {
  return apiPost(`/ops/${encodeURIComponent(service)}/dlt/${id}/replay`, DeadLetterRecordSchema)
}

export function replayDltBatch(service: string, ids: number[]): Promise<DltReplayBatchResult> {
  return apiPost(
    `/ops/${encodeURIComponent(service)}/dlt/replay-batch`,
    DltReplayBatchResultSchema,
    { ids },
  )
}

export function ignoreDltEvent(
  service: string,
  id: number,
  note?: string,
): Promise<DeadLetterRecord> {
  const trimmed = note?.trim()
  return apiPost(
    `/ops/${encodeURIComponent(service)}/dlt/${id}/ignore`,
    DeadLetterRecordSchema,
    trimmed ? { note: trimmed } : {},
  )
}

export function listOutboxEvents(
  service: string,
  params: ListOpsParams<OutboxStatus>,
): Promise<Page<OutboxRecord>> {
  const qs = new URLSearchParams({
    page: String(params.page),
    size: String(params.size),
  })
  if (params.status) {
    qs.set("status", params.status)
  }
  const trimmedTopic = params.topic?.trim()
  if (trimmedTopic) {
    qs.set("topic", trimmedTopic)
  }
  return apiGet(
    `/ops/${encodeURIComponent(service)}/outbox?${qs.toString()}`,
    pageSchema(OutboxRecordSchema),
  )
}

export function retryOutboxEvent(service: string, id: number): Promise<OutboxRecord> {
  return apiPost(`/ops/${encodeURIComponent(service)}/outbox/${id}/retry`, OutboxRecordSchema)
}
