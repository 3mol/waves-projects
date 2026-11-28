import { listDltEvents, listOutboxEvents } from "@/lib/api/ops"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import {
  DLT_OPS_SERVICES,
  type DltServiceCode,
  type DltStatus,
  OUTBOX_OPS_SERVICES,
  type OutboxServiceCode,
  type OutboxStatus,
} from "@/lib/schemas/ops"
import { useQueries } from "@tanstack/react-query"

export function useDltList(
  service: DltServiceCode,
  status: DltStatus | undefined,
  topic: string,
  enabled = true,
) {
  const trimmedTopic = topic.trim()
  return usePagedQuery({
    queryKey: ["ops", "dlt", "list", service, { status, topic: trimmedTopic }],
    fetcher: (page, size) =>
      listDltEvents(service, {
        status,
        topic: trimmedTopic || undefined,
        page,
        size,
      }),
    enabled,
    queryOptions: { retry: false },
  })
}

export function useDltOpenCounts(enabled = true) {
  const results = useQueries({
    queries: DLT_OPS_SERVICES.map((svc) => ({
      queryKey: ["ops", "dlt", "open-count", svc.code],
      queryFn: () => listDltEvents(svc.code, { status: "OPEN", page: 0, size: 1 }),
      enabled,
      retry: false,
      staleTime: 15_000,
    })),
  })

  const counts = {} as Record<DltServiceCode, number | null>
  DLT_OPS_SERVICES.forEach((svc, idx) => {
    const res = results[idx]
    counts[svc.code] = res?.data ? res.data.total : null
  })
  return {
    counts,
    isLoading: results.some((r) => r.isLoading),
  }
}

export function useOutboxList(
  service: OutboxServiceCode,
  status: OutboxStatus | undefined,
  topic: string,
  enabled = true,
) {
  const trimmedTopic = topic.trim()
  return usePagedQuery({
    queryKey: ["ops", "outbox", "list", service, { status, topic: trimmedTopic }],
    fetcher: (page, size) =>
      listOutboxEvents(service, {
        status,
        topic: trimmedTopic || undefined,
        page,
        size,
      }),
    enabled,
    queryOptions: { retry: false },
  })
}

export function useOutboxDeadCounts(enabled = true) {
  const results = useQueries({
    queries: OUTBOX_OPS_SERVICES.map((svc) => ({
      queryKey: ["ops", "outbox", "dead-count", svc.code],
      queryFn: () => listOutboxEvents(svc.code, { status: "DEAD", page: 0, size: 1 }),
      enabled,
      retry: false,
      staleTime: 15_000,
    })),
  })

  const counts = {} as Record<OutboxServiceCode, number | null>
  OUTBOX_OPS_SERVICES.forEach((svc, idx) => {
    const res = results[idx]
    counts[svc.code] = res?.data ? res.data.total : null
  })
  return {
    counts,
    isLoading: results.some((r) => r.isLoading),
  }
}
