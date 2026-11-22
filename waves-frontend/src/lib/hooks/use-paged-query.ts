import type { Page } from "@/lib/schemas/common"
import type { PaginationSearch } from "@/lib/search"
import { type UseQueryOptions, keepPreviousData, useQuery } from "@tanstack/react-query"
import { useNavigate, useSearch } from "@tanstack/react-router"

const DEFAULT_FIRST_PAGE = 0
const DEFAULT_PAGE_SIZE = 20

interface PagedQueryPagination {
  page: number
  size: number
  total: number
  onPageChange: (page: number) => void
  onSizeChange: (size: number) => void
}

interface UsePagedQueryOptions<TData> {
  queryKey: string | readonly unknown[]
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
  pagination: PagedQueryPagination | undefined
  setPage: (page: number) => void
  setSize: (size: number) => void
}

export function usePagedQuery<TData>({
  queryKey,
  fetcher,
  initialSize = DEFAULT_PAGE_SIZE,
  enabled = true,
  queryOptions,
}: UsePagedQueryOptions<TData>): UsePagedQueryResult<TData> {
  // 分页状态存 URL search params（由 _authed 布局路由的 validateSearch 声明）：
  // 刷新 / 回退 / 分享链接不丢页码；URL 未携带时回退到默认值。
  const search = useSearch({ strict: false }) as PaginationSearch
  const navigate = useNavigate()

  const page = search.page ?? DEFAULT_FIRST_PAGE
  const size = search.size ?? initialSize

  function setSearch(changes: Partial<{ page: number; size: number }>) {
    navigate({
      to: ".",
      search: (prev: PaginationSearch) => {
        const next: PaginationSearch = { ...prev, ...changes }
        // 默认首页不写入 URL，保持链接干净
        if (next.page === DEFAULT_FIRST_PAGE) {
          next.page = undefined
        }
        return next
      },
    })
  }

  function setPage(nextPage: number) {
    setSearch({ page: nextPage })
  }

  function setSize(nextSize: number) {
    // 改变每页条数后回到第 1 页
    setSearch({ page: DEFAULT_FIRST_PAGE, size: nextSize })
  }

  const baseKey = Array.isArray(queryKey) ? queryKey : [queryKey]

  const query = useQuery({
    queryKey: [...baseKey, { page, size }],
    queryFn: () => fetcher(page, size),
    enabled,
    // 翻页 / 改每页条数时保留上一页数据，表格不闪骨架屏
    placeholderData: keepPreviousData,
    ...queryOptions,
  })

  const data = query.data
  const pagination: PagedQueryPagination | undefined = data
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
