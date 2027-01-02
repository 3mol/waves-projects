import {
  type SourcingDraftFilters,
  createSourcingJob,
  getSourcingDraft,
  getSourcingProviders,
  ignoreSourcingDraft,
  importSourcingDraft,
  listSourcingDrafts,
  listSourcingJobs,
  retrySourcingDraftMedia,
  syncSourcingJob,
  updateSourcingDraft,
} from "@/lib/api/sourcing"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { CreateSourcingJobRequest, UpdateSourcingDraftRequest } from "@/lib/schemas/sourcing"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useSourcingProviders() {
  return useQuery({
    queryKey: ["sourcing", "providers"],
    queryFn: () => getSourcingProviders(),
    staleTime: 30_000,
  })
}

export function useRecentSourcingJobs() {
  return useQuery({
    queryKey: ["sourcing", "jobs", "recent"],
    queryFn: () => listSourcingJobs(0, 10),
    refetchInterval: (query) => {
      const jobs = query.state.data?.content ?? []
      const hasActive = jobs.some((j) => j.status === "RUNNING" || j.status === "PENDING")
      return hasActive ? 3000 : false
    },
  })
}

export function useSourcingDraftList(filters?: SourcingDraftFilters) {
  return usePagedQuery({
    queryKey: [
      "sourcing",
      "drafts",
      {
        draftStatus: filters?.draftStatus ?? "",
        keyword: filters?.keyword ?? "",
        sourceOfferId: filters?.sourceOfferId ?? "",
        jobCode: filters?.jobCode ?? "",
      },
    ],
    fetcher: (page, size) => listSourcingDrafts(page, size, filters),
  })
}

export function useSourcingDraftDetail(draftCode: string | undefined) {
  return useQuery({
    queryKey: ["sourcing", "draft", draftCode ?? ""],
    queryFn: () => getSourcingDraft(draftCode as string),
    enabled: Boolean(draftCode?.trim()),
  })
}

export function useCreateSourcingJob() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (body: CreateSourcingJobRequest) => createSourcingJob(body),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["sourcing", "jobs"] }),
        queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] }),
        queryClient.invalidateQueries({ queryKey: ["assets"] }),
      ])
    },
  })
}

export function useSyncSourcingJob() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (jobCode: string) => syncSourcingJob(jobCode),
    onSuccess: async () => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["sourcing", "jobs"] }),
        queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] }),
        queryClient.invalidateQueries({ queryKey: ["assets"] }),
      ])
    },
  })
}

export function useUpdateSourcingDraft() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ draftCode, body }: { draftCode: string; body: UpdateSourcingDraftRequest }) =>
      updateSourcingDraft(draftCode, body),
    onSuccess: async (data) => {
      queryClient.setQueryData(["sourcing", "draft", data.draftCode], data)
      await queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] })
    },
  })
}

export function useRetrySourcingDraftMedia() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ draftCode, mediaUploader }: { draftCode: string; mediaUploader?: string }) =>
      retrySourcingDraftMedia(draftCode, mediaUploader),
    onSuccess: async (data) => {
      queryClient.setQueryData(["sourcing", "draft", data.draftCode], data)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] }),
        queryClient.invalidateQueries({ queryKey: ["assets"] }),
      ])
    },
  })
}

export function useImportSourcingDraft() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (draftCode: string) => importSourcingDraft(draftCode),
    onSuccess: async (_data, draftCode) => {
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["sourcing", "draft", draftCode] }),
        queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] }),
        queryClient.invalidateQueries({ queryKey: ["spu"] }),
        queryClient.invalidateQueries({ queryKey: ["sku"] }),
        queryClient.invalidateQueries({ queryKey: ["attr-def"] }),
      ])
    },
  })
}

export function useIgnoreSourcingDraft() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ draftCode, restore }: { draftCode: string; restore?: boolean }) =>
      ignoreSourcingDraft(draftCode, restore),
    onSuccess: async (data) => {
      queryClient.setQueryData(["sourcing", "draft", data.draftCode], data)
      await queryClient.invalidateQueries({ queryKey: ["sourcing", "drafts"] })
    },
  })
}
