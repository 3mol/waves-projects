import { apiGet, apiPost } from "@/lib/api/client"
import { type Page, pageSchema } from "@/lib/schemas/common"
import {
  type DeadLetterRecord,
  DeadLetterRecordSchema,
  type DltReplayBatchResult,
  DltReplayBatchResultSchema,
  type DltServiceCode,
  type DltStatus,
  type OutboxRecord,
  OutboxRecordSchema,
  type OutboxServiceCode,
  type OutboxStatus,
} from "@/lib/schemas/ops"

export interface ListOpsParams<TStatus extends string> {
  status?: TStatus
  topic?: string
  page: number
  size: number
}

export function listDltEvents(
  service: DltServiceCode,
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
  return apiGet(`/ops/${service}/dlt?${qs.toString()}`, pageSchema(DeadLetterRecordSchema))
}

export function getDltEvent(service: DltServiceCode, id: number): Promise<DeadLetterRecord> {
  return apiGet(`/ops/${service}/dlt/${id}`, DeadLetterRecordSchema)
}

export function replayDltEvent(service: DltServiceCode, id: number): Promise<DeadLetterRecord> {
  return apiPost(`/ops/${service}/dlt/${id}/replay`, DeadLetterRecordSchema)
}

export function replayDltBatch(
  service: DltServiceCode,
  ids: number[],
): Promise<DltReplayBatchResult> {
  return apiPost(`/ops/${service}/dlt/replay-batch`, DltReplayBatchResultSchema, { ids })
}

export function ignoreDltEvent(
  service: DltServiceCode,
  id: number,
  note?: string,
): Promise<DeadLetterRecord> {
  const trimmed = note?.trim()
  return apiPost(
    `/ops/${service}/dlt/${id}/ignore`,
    DeadLetterRecordSchema,
    trimmed ? { note: trimmed } : {},
  )
}

export function listOutboxEvents(
  service: OutboxServiceCode,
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
  return apiGet(`/ops/${service}/outbox?${qs.toString()}`, pageSchema(OutboxRecordSchema))
}

export function retryOutboxEvent(service: OutboxServiceCode, id: number): Promise<OutboxRecord> {
  return apiPost(`/ops/${service}/outbox/${id}/retry`, OutboxRecordSchema)
}
