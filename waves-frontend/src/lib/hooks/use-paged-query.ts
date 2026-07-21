import type { Page } from "@/lib/schemas/common"
import { type UseQueryOptions, useQuery } from "@tanstack/react-query"
import { useState } from "react"

interface DataTablePagination {
  page: number
  size: number
  total: number
  onPageChange: (page: number) => void
  onSizeChange: (size: number) => void
}

interface UsePagedQueryOptions<TData> {
  queryKey: string
  fetcher: (page: number, size: number) => Promise<Page<TData>>
  initialSize?: number
  enabled?: boolean
  queryOptions?: Omit<UseQueryOptions<Page<TData>>, "queryKey" | "queryFn">
}

interface UsePagedQueryResult<TData> {
  content: TData[] | undefined
  total: number
  page: number
  size: number
  isLoading: boolean
  error: unknown
  pagination: DataTablePagination | undefined
  setPage: (page: number) => void
  setSize: (size: number) => void
}

export function usePagedQuery<TData>({
  queryKey,
  fetcher,
  initialSize = 20,
  enabled = true,
  queryOptions,
}: UsePagedQueryOptions<TData>): UsePagedQueryResult<TData> {
  const [page, setPage] = useState(0)
  const [size, setSizeState] = useState(initialSize)

  function setSize(next: number) {
    setSizeState(next)
    setPage(0)
  }

  const query = useQuery({
    queryKey: [queryKey, { page, size }],
    queryFn: () => fetcher(page, size),
    enabled,
    ...queryOptions,
  })

  const data = query.data
  const pagination: DataTablePagination | undefined = data
    ? {
        page,
        size,
        total: data.total,
        onPageChange: setPage,
        onSizeChange: setSize,
      }
    : undefined

  return {
    content: data?.content,
    total: data?.total ?? 0,
    page,
    size,
    isLoading: query.isLoading,
    error: query.error,
    pagination,
    setPage,
    setSize,
  }
}
