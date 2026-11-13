import { Button } from "@/components/ui/button"
import { Skeleton } from "@/components/ui/skeleton"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { PAGE_SIZE_OPTIONS } from "@/lib/schemas/common"
import { cn } from "@/lib/utils"
import { type ColumnDef, flexRender, getCoreRowModel, useReactTable } from "@tanstack/react-table"
import { ChevronLeftIcon, ChevronRightIcon } from "lucide-react"

interface DataTableProps<TData, TValue> {
  columns: ColumnDef<TData, TValue>[]
  data?: TData[]
  isLoading?: boolean
  loadingRows?: number
  error?: { message: string } | null
  onRowClick?: (row: TData) => void
  emptyState?: React.ReactNode
  skeletonCols?: number
  pagination?: {
    page: number
    size: number
    total: number
    onPageChange: (page: number) => void
    onSizeChange: (size: number) => void
  }
}

export function DataTable<TData, TValue>({
  columns,
  data,
  isLoading,
  loadingRows = 5,
  error,
  onRowClick,
  emptyState,
  skeletonCols = 5,
  pagination,
}: DataTableProps<TData, TValue>) {
  const table = useReactTable({
    data: data ?? [],
    columns,
    getCoreRowModel: getCoreRowModel(),
  })

  if (isLoading) {
    return (
      <Table>
        <TableBody>
          {Array.from({ length: loadingRows }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行，无稳定 id，索引作 key 安全
            <TableRow key={i}>
              {Array.from({ length: skeletonCols }).map((__, j) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行，无稳定 id，索引作 key 安全
                <TableCell key={j}>
                  <Skeleton className="h-5 w-full" />
                </TableCell>
              ))}
            </TableRow>
          ))}
        </TableBody>
      </Table>
    )
  }

  if (error) {
    return (
      <div className="text-destructive py-8 text-center text-sm">加载失败：{error.message}</div>
    )
  }

  if (!data || data.length === 0) {
    return (
      <div className="text-muted-foreground py-8 text-center text-sm">
        {emptyState ?? "暂无数据"}
      </div>
    )
  }

  const totalPages = pagination ? Math.max(1, Math.ceil(pagination.total / pagination.size)) : 1

  return (
    <div className="space-y-3">
      <Table>
        <TableHeader>
          {table.getHeaderGroups().map((hg) => (
            <TableRow key={hg.id}>
              {hg.headers.map((header) => (
                <TableHead key={header.id}>
                  {header.isPlaceholder
                    ? null
                    : flexRender(header.column.columnDef.header, header.getContext())}
                </TableHead>
              ))}
            </TableRow>
          ))}
        </TableHeader>
        <TableBody>
          {table.getRowModel().rows.map((row) => (
            <TableRow
              key={row.id}
              className={cn(onRowClick && "cursor-pointer")}
              onClick={() => onRowClick?.(row.original)}
            >
              {row.getVisibleCells().map((cell) => (
                <TableCell key={cell.id}>
                  {flexRender(cell.column.columnDef.cell, cell.getContext())}
                </TableCell>
              ))}
            </TableRow>
          ))}
        </TableBody>
      </Table>

      {pagination && (
        <div className="flex flex-wrap items-center justify-between gap-3 px-1 text-sm">
          <div className="text-muted-foreground">共 {pagination.total} 条</div>
          <div className="flex items-center gap-3">
            <div className="flex items-center gap-2">
              <span className="text-muted-foreground">每页</span>
              <select
                className="border-input bg-background h-8 rounded-md border px-2 text-sm"
                value={pagination.size}
                onChange={(e) => pagination.onSizeChange(Number(e.target.value))}
              >
                {PAGE_SIZE_OPTIONS.map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </select>
            </div>
            <div className="flex items-center gap-1">
              <Button
                variant="outline"
                size="icon"
                className="size-8"
                disabled={pagination.page <= 0}
                onClick={() => pagination.onPageChange(pagination.page - 1)}
              >
                <ChevronLeftIcon className="size-4" />
              </Button>
              <span className="text-muted-foreground px-2">
                第 {pagination.page + 1} / {totalPages} 页
              </span>
              <Button
                variant="outline"
                size="icon"
                className="size-8"
                disabled={pagination.page >= totalPages - 1}
                onClick={() => pagination.onPageChange(pagination.page + 1)}
              >
                <ChevronRightIcon className="size-4" />
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}
