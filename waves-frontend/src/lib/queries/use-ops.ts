import { getOpsEventsCatalog, listDltEvents, listOutboxEvents } from "@/lib/api/ops"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { DltStatus, OpsServiceEntry, OutboxStatus } from "@/lib/schemas/ops"
import { useQueries, useQuery } from "@tanstack/react-query"

export function useOpsEventsCatalog(enabled = true) {
  return useQuery({
    queryKey: ["ops", "events", "catalog"],
    queryFn: getOpsEventsCatalog,
    enabled,
    retry: false,
    staleTime: 60_000,
  })
}

export function useDltList(
  service: string | undefined,
  status: DltStatus | undefined,
  topic: string,
  enabled = true,
) {
  const trimmedTopic = topic.trim()
  return usePagedQuery({
    queryKey: ["ops", "dlt", "list", service ?? "", { status, topic: trimmedTopic }],
    fetcher: (page, size) => {
      if (!service) {
        return Promise.resolve({ content: [], total: 0, page, size })
      }
      return listDltEvents(service, {
        status,
        topic: trimmedTopic || undefined,
        page,
        size,
      })
    },
    enabled: enabled && Boolean(service),
    queryOptions: { retry: false },
  })
}

export function useDltOpenCounts(services: readonly OpsServiceEntry[], enabled = true) {
  const results = useQueries({
    queries: services.map((svc) => ({
      queryKey: ["ops", "dlt", "open-count", svc.code],
      queryFn: () => listDltEvents(svc.code, { status: "OPEN", page: 0, size: 1 }),
      enabled,
      retry: false,
      staleTime: 15_000,
    })),
  })

  const counts: Record<string, number | null> = {}
  services.forEach((svc, idx) => {
    const res = results[idx]
    counts[svc.code] = res?.data ? res.data.total : null
  })
  return {
    counts,
    isLoading: results.some((r) => r.isLoading),
  }
}

export function useOutboxList(
  service: string | undefined,
  status: OutboxStatus | undefined,
  topic: string,
  enabled = true,
) {
  const trimmedTopic = topic.trim()
  return usePagedQuery({
    queryKey: ["ops", "outbox", "list", service ?? "", { status, topic: trimmedTopic }],
    fetcher: (page, size) => {
      if (!service) {
        return Promise.resolve({ content: [], total: 0, page, size })
      }
      return listOutboxEvents(service, {
        status,
        topic: trimmedTopic || undefined,
        page,
        size,
      })
    },
    enabled: enabled && Boolean(service),
    queryOptions: { retry: false },
  })
}

export function useOutboxDeadCounts(services: readonly OpsServiceEntry[], enabled = true) {
  const results = useQueries({
    queries: services.map((svc) => ({
      queryKey: ["ops", "outbox", "dead-count", svc.code],
      queryFn: () => listOutboxEvents(svc.code, { status: "DEAD", page: 0, size: 1 }),
      enabled,
      retry: false,
      staleTime: 15_000,
    })),
  })

  const counts: Record<string, number | null> = {}
  services.forEach((svc, idx) => {
    const res = results[idx]
    counts[svc.code] = res?.data ? res.data.total : null
  })
  return {
    counts,
    isLoading: results.some((r) => r.isLoading),
  }
}
