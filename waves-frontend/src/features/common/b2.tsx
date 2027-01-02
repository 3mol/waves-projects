import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { cn, formatDateTime } from "@/lib/utils"
import { Link } from "@tanstack/react-router"
import { ArrowLeft, ChevronLeftIcon, ChevronRightIcon } from "lucide-react"
import { useState } from "react"

/**
 * B2 设计规范组件层（白底蓝图，定稿稿 b2-stone-white）：
 * KpiCards / B2Badge / B2Table+B2Pager / InfoCard / SectionTitle。
 * 推广到其他域时整层 import 复用；token 与稿一致——
 * paper #f7f8fa / line #e4e6ea / accent #2456d6 / 圆角 panel 12 卡 10。
 */

// ---- KPI 统计卡 ----

export function KpiCard({
  emoji,
  label,
  value,
  tone,
  loading,
}: {
  emoji: string
  label: string
  value: number
  tone?: string
  loading?: boolean
}) {
  return (
    <div className="rounded-xl border bg-card px-4 pt-3 pb-2.5">
      <div className="text-muted-foreground flex items-center gap-1.5 text-[11.5px] font-semibold">
        <span className="text-[15px] leading-none">{emoji}</span>
        {label}
      </div>
      <div className={cn("mt-0.5 font-mono text-2xl font-medium tracking-tight", tone)}>
        {loading ? "–" : value}
      </div>
    </div>
  )
}

// ---- 状态徽章（B2 胶囊：色调底 + 无圆点前缀）----

const B2_TONES: Record<string, string> = {
  // draft / 初始系：muted + paper 底 + 描边
  DRAFT: "text-muted-foreground bg-muted/60 border",
  PENDING: "text-muted-foreground bg-muted/60 border",
  CREATED: "text-muted-foreground bg-muted/60 border",
  OFF_SALE: "text-muted-foreground bg-muted/60 border",
  ADJUSTMENT: "text-muted-foreground bg-muted/60 border",
  TEXT: "text-muted-foreground bg-muted/60 border",
  // confirmed / 进行中系：蓝图蓝
  CONFIRMED: "text-blue-700 bg-blue-50",
  SUBMITTED: "text-blue-700 bg-blue-50",
  PERFORMING: "text-blue-700 bg-blue-50",
  RUNNING: "text-blue-700 bg-blue-50",
  PROCESSING: "text-blue-700 bg-blue-50",
  WAREHOUSE_PROCESSING: "text-blue-700 bg-blue-50",
  FULFILLING: "text-blue-700 bg-blue-50",
  PICKING: "text-blue-700 bg-blue-50",
  RECONCILED: "text-blue-700 bg-blue-50",
  LABEL_PRINTED: "text-blue-700 bg-blue-50",
  PICKED_UP: "text-blue-700 bg-blue-50",
  ORDER_OUTBOUND: "text-blue-700 bg-blue-50",
  TRANSFER_OUT: "text-blue-700 bg-blue-50",
  ORDER_UNLOCK: "text-blue-700 bg-blue-50",
  SINGLE: "text-blue-700 bg-blue-50",
  NUMBER: "text-blue-700 bg-blue-50",
  // 待运输 / 运输中 / 部分状态系：琥珀
  WAIT_TRANSPORT: "text-amber-700 bg-amber-50",
  DISPATCHING: "text-amber-700 bg-amber-50",
  DISPATCHED: "text-amber-700 bg-amber-50",
  IN_TRANSIT: "text-amber-700 bg-amber-50",
  PACKED: "text-amber-700 bg-amber-50",
  SHIPPED: "text-amber-700 bg-amber-50",
  HANDED_OVER: "text-amber-700 bg-amber-50",
  PARTIAL_RECEIVED: "text-amber-700 bg-amber-50",
  PARTIALLY_PAID: "text-amber-700 bg-amber-50",
  PAYABLE: "text-amber-700 bg-amber-50",
  PAYMENT: "text-amber-700 bg-amber-50",
  CUSTOMS_CLEARED: "text-amber-700 bg-amber-50",
  OUT_FOR_DELIVERY: "text-amber-700 bg-amber-50",
  SUSPENDED: "text-amber-700 bg-amber-50",
  ORDER_LOCK: "text-amber-700 bg-amber-50",
  TRANSFER_IN_TRANSIT: "text-amber-700 bg-amber-50",
  QUALITY_HOLD: "text-amber-700 bg-amber-50",
  BUNDLE: "text-amber-700 bg-amber-50",
  ENUM: "text-amber-700 bg-amber-50",
  PARTIAL_SUCCESS: "text-amber-700 bg-amber-50",
  IGNORED: "text-muted-foreground bg-muted/60 border",
  OFF: "text-muted-foreground bg-muted/60 border",
  CENTRAL: "text-blue-700 bg-blue-50",
  LOGICAL: "text-indigo-700 bg-indigo-50",
  EXCLUSIVE: "text-amber-700 bg-amber-50",
  SHARED_POOL: "text-blue-700 bg-blue-50",
  SKIPPED_STALE: "text-amber-700 bg-amber-50",
  SKIPPED_UNSUPPORTED: "text-muted-foreground bg-muted/60 border",
  PUBLISHING: "text-blue-700 bg-blue-50",
  PUBLISHED: "text-emerald-700 bg-emerald-50",
  PUBLISH_FAILED: "text-red-700 bg-red-50",
  UNPUBLISHED: "text-amber-700 bg-amber-50",
  // 完成 / 在售 / 启用：绿
  COMPLETED: "text-emerald-700 bg-emerald-50",
  FINISHED: "text-emerald-700 bg-emerald-50",
  SUCCESS: "text-emerald-700 bg-emerald-50",
  REPLAYED: "text-emerald-700 bg-emerald-50",
  SENT: "text-emerald-700 bg-emerald-50",
  ENABLED: "text-emerald-700 bg-emerald-50",
  ON: "text-emerald-700 bg-emerald-50",
  ACTIVE: "text-emerald-700 bg-emerald-50",
  ON_SALE: "text-emerald-700 bg-emerald-50",
  FULLY_RECEIVED: "text-emerald-700 bg-emerald-50",
  RETURNED: "text-emerald-700 bg-emerald-50",
  DELIVERED: "text-emerald-700 bg-emerald-50",
  PAID: "text-emerald-700 bg-emerald-50",
  CLOSED: "text-emerald-700 bg-emerald-50",
  RECEIVABLE: "text-emerald-700 bg-emerald-50",
  RECEIPT: "text-emerald-700 bg-emerald-50",
  PURCHASE_INBOUND: "text-emerald-700 bg-emerald-50",
  RETURN_INBOUND: "text-emerald-700 bg-emerald-50",
  TRANSFER_IN: "text-emerald-700 bg-emerald-50",
  QUALITY_RELEASE: "text-emerald-700 bg-emerald-50",
  // 取消 / 失败 / 异常 / 停用：红
  CANCELLED: "text-red-700 bg-red-50",
  FAILED: "text-red-700 bg-red-50",
  OPEN: "text-red-700 bg-red-50",
  DEAD: "text-red-700 bg-red-50",
  EXCEPTION: "text-red-700 bg-red-50",
  DISABLED: "text-red-700 bg-red-50",
  INACTIVE: "text-red-700 bg-red-50",
}

export function B2Badge({ status, labels }: { status: string; labels: Record<string, string> }) {
  return (
    <span
      className={cn(
        "inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold",
        B2_TONES[status] ?? "text-muted-foreground bg-muted/60 border",
      )}
    >
      {labels[status] ?? status}
    </span>
  )
}

// ---- 表格 + 分页（B2：panel 12 圆角、表头 paper 底、行 hover、底部 pager）----

export interface B2Pagination {
  page: number
  size: number
  total: number
  onPageChange: (page: number) => void
  onSizeChange: (size: number) => void
}

/** 计算当前页展示的数据区间（1-based；total=0 时返回 0..0）。 */
export function computePaginationRange(
  page: number,
  size: number,
  total: number,
): { start: number; end: number } {
  if (total <= 0) return { start: 0, end: 0 }
  const start = page * size + 1
  const end = Math.min((page + 1) * size, total)
  return { start: Math.min(start, total), end }
}

export function B2Table<T>({
  columns,
  data,
  loading,
  error,
  onRowClick,
  pagination,
  rowKey,
  emptyText = "暂无数据",
}: {
  columns: {
    key: string
    header: React.ReactNode
    className?: string
    cell: (row: T) => React.ReactNode
  }[]
  /** 稳定行键（单据编码等）；不提供时回落行索引。 */
  rowKey?: (row: T) => string
  data: T[]
  loading?: boolean
  error?: Error | null
  onRowClick?: (row: T) => void
  pagination?: B2Pagination
  emptyText?: string
}) {
  const totalPages = pagination ? Math.max(1, Math.ceil(pagination.total / pagination.size)) : 1
  const range = pagination
    ? computePaginationRange(pagination.page, pagination.size, pagination.total)
    : { start: 0, end: 0 }

  return (
    <div className="overflow-hidden rounded-xl border">
      <Table>
        <TableHeader>
          <TableRow className="bg-muted/50 hover:bg-muted/50">
            {columns.map((c) => (
              <TableHead key={c.key} className={cn("text-xs font-semibold", c.className)}>
                {c.header}
              </TableHead>
            ))}
          </TableRow>
        </TableHeader>
        <TableBody>
          {loading ? (
            Array.from({ length: 5 }).map((_, i) => (
              // biome-ignore lint/suspicious/noArrayIndexKey: 骨架占位行
              <TableRow key={i}>
                {columns.map((c) => (
                  <TableCell key={c.key} className="px-4 py-3">
                    <div className="bg-muted h-4 w-full animate-pulse rounded" />
                  </TableCell>
                ))}
              </TableRow>
            ))
          ) : error ? (
            <TableRow>
              <TableCell colSpan={columns.length} className="text-destructive p-4 text-sm">
                加载失败：{error.message}
              </TableCell>
            </TableRow>
          ) : data.length === 0 ? (
            <TableRow>
              <TableCell
                colSpan={columns.length}
                className="text-muted-foreground p-8 text-center text-sm"
              >
                {emptyText}
              </TableCell>
            </TableRow>
          ) : (
            data.map((row, i) => (
              <TableRow
                key={rowKey?.(row) ?? `row-${i}`}
                className={cn("cursor-pointer px-4 py-3", onRowClick && "hover:bg-muted/50")}
                onClick={() => onRowClick?.(row)}
              >
                {columns.map((c) => (
                  <TableCell key={c.key} className={cn("px-4 py-3", c.className)}>
                    {c.cell(row)}
                  </TableCell>
                ))}
              </TableRow>
            ))
          )}
        </TableBody>
      </Table>
      {pagination && (
        <div className="bg-muted/50 flex items-center justify-between border-t px-4 py-2.5">
          <span className="text-muted-foreground text-xs">
            共 {pagination.total} 条 · 当前第 {range.start}–{range.end} 条
          </span>
          <div className="flex items-center gap-1">
            <button
              type="button"
              aria-label="上一页"
              className="bg-background text-muted-foreground flex size-7 items-center justify-center rounded-md border disabled:opacity-40"
              disabled={pagination.page === 0}
              onClick={() => pagination.onPageChange(pagination.page - 1)}
            >
              <ChevronLeftIcon className="size-4" />
            </button>
            {pageNumbers(pagination.page, totalPages).map((p, idx) =>
              p === -1 ? (
                // biome-ignore lint/suspicious/noArrayIndexKey: 省略号占位
                <span key={`gap-${idx}`} className="text-muted-foreground px-1 text-xs">
                  …
                </span>
              ) : (
                <button
                  key={p}
                  type="button"
                  className={cn(
                    "bg-background flex size-7 items-center justify-center rounded-md border text-xs font-medium",
                    p === pagination.page
                      ? "border-primary bg-primary/10 font-bold text-primary"
                      : "text-muted-foreground hover:text-foreground",
                  )}
                  onClick={() => pagination.onPageChange(p)}
                >
                  {p + 1}
                </button>
              ),
            )}
            <button
              type="button"
              aria-label="下一页"
              className="bg-background text-muted-foreground flex size-7 items-center justify-center rounded-md border disabled:opacity-40"
              disabled={pagination.page >= totalPages - 1}
              onClick={() => pagination.onPageChange(pagination.page + 1)}
            >
              <ChevronRightIcon className="size-4" />
            </button>
            <select
              aria-label="每页条数"
              value={pagination.size}
              onChange={(e) => pagination.onSizeChange(Number(e.target.value))}
              className="bg-background text-muted-foreground ml-2.5 h-7 rounded-md border px-1.5 text-xs"
            >
              {[20, 50, 100].map((n) => (
                <option key={n} value={n}>
                  {n} 条/页
                </option>
              ))}
            </select>
          </div>
        </div>
      )}
    </div>
  )
}

/** 页码序列（当前页邻域 ±1 + 首尾，间隔用 -1 表示省略号）。 */
function pageNumbers(page: number, totalPages: number): number[] {
  if (totalPages <= 7) return Array.from({ length: totalPages }, (_, i) => i)
  const pages = new Set<number>([0, totalPages - 1, page - 1, page, page + 1])
  const sorted = [...pages].filter((p) => p >= 0 && p < totalPages).sort((a, b) => a - b)
  const result: number[] = []
  for (let i = 0; i < sorted.length; i++) {
    if (i > 0 && sorted[i] - sorted[i - 1] > 1) result.push(-1)
    result.push(sorted[i])
  }
  return result
}

// ---- 详情页小组件 ----

export function InfoCard({ label, children }: { label: string; children: React.ReactNode }) {
  const dim = children === "—"
  return (
    <div className="rounded-lg border px-4 py-3">
      <div className="text-muted-foreground mb-0.5 text-xs font-medium">{label}</div>
      <div
        className={cn(
          "font-mono text-[13.5px] font-medium",
          dim && "text-muted-foreground font-normal",
        )}
      >
        {children}
      </div>
    </div>
  )
}

/** 列表统一双时间单元格：单列纵向展示创建时间（创）与修改时间（改）。 */
export function AuditTimeCell({
  createdAt,
  updatedAt,
}: {
  createdAt?: string | null
  updatedAt?: string | null
}) {
  const createdText = formatDateTime(createdAt)
  const updatedText = formatDateTime(updatedAt)
  return (
    <div
      className="flex flex-col gap-0.5 font-mono text-[11.5px] leading-tight whitespace-nowrap tabular-nums"
      title={`创建时间：${createdText}\n修改时间：${updatedText}`}
    >
      <div className="text-muted-foreground flex items-center gap-1.5">
        <span className="bg-muted text-muted-foreground inline-flex h-4 w-4 shrink-0 items-center justify-center rounded font-sans text-[10px] font-medium">
          创
        </span>
        <span>{createdText}</span>
      </div>
      <div className="text-muted-foreground/80 flex items-center gap-1.5">
        <span className="bg-muted text-muted-foreground inline-flex h-4 w-4 shrink-0 items-center justify-center rounded font-sans text-[10px] font-medium">
          改
        </span>
        <span>{updatedText}</span>
      </div>
    </div>
  )
}

/** B2Table 通用时间列定义：表头统一为“时间”，单列展示创建/修改双时间。 */
export function auditTimeColumn<T extends { createdAt?: string | null; updatedAt?: string | null }>(
  header = "时间",
) {
  return {
    key: "auditTime",
    header,
    className: "w-[168px]",
    cell: (row: T) => <AuditTimeCell createdAt={row.createdAt} updatedAt={row.updatedAt} />,
  }
}

export function SectionTitle({ children, note }: { children: React.ReactNode; note?: string }) {
  return (
    <h3 className="mt-6 mb-2 text-[13px] font-bold">
      {children}
      {note ? <span className="text-muted-foreground ml-2 text-xs font-normal">{note}</span> : null}
    </h3>
  )
}

export function B2PageHeader({
  title,
  actions,
}: {
  title: string
  actions?: React.ReactNode
}) {
  return (
    <div className="flex items-end justify-between gap-4 pb-1">
      <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
      {actions ? <div className="flex gap-2">{actions}</div> : null}
    </div>
  )
}

export function FilterChips({
  items,
  active,
  onChange,
}: {
  items: string[]
  active: number
  onChange: (i: number) => void
}) {
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      {items.map((label, i) => (
        <button
          key={label}
          type="button"
          onClick={() => onChange(i)}
          className={cn(
            "h-8 rounded-full border px-3.5 text-[13px] font-medium transition-colors",
            i === active
              ? "border-transparent bg-primary/10 font-semibold text-primary"
              : "text-muted-foreground hover:text-foreground",
          )}
        >
          {label}
        </button>
      ))}
    </div>
  )
}

/** 详情页操作按钮的 pending 态包装（B2：主/次按钮）。 */
export function ActionButton({
  label,
  pending,
  onClick,
  variant = "default",
  disabled,
}: {
  label: string
  pending: boolean
  onClick: () => void
  variant?: "default" | "outline" | "destructive"
  disabled?: boolean
}) {
  return (
    <Button
      size="sm"
      variant={variant}
      disabled={disabled || pending}
      onClick={onClick}
      className="rounded-lg"
    >
      {pending ? `${label}中…` : label}
    </Button>
  )
}

/** 危险/取消类操作按钮：统一红色警告风格并在执行前弹出确认对话框。 */
export function ConfirmActionButton({
  label,
  pending,
  onConfirm,
  disabled,
  confirmTitle,
  confirmDescription,
  confirmLabel,
  variant = "destructive",
  className,
}: {
  label: string
  pending: boolean
  onConfirm: () => Promise<unknown>
  disabled?: boolean
  confirmTitle?: string
  confirmDescription?: React.ReactNode
  confirmLabel?: string
  variant?: "destructive" | "outline"
  className?: string
}) {
  const [open, setOpen] = useState(false)

  async function handleConfirm() {
    try {
      await onConfirm()
    } finally {
      setOpen(false)
    }
  }

  return (
    <>
      <Button
        size="sm"
        variant={variant}
        disabled={disabled || pending}
        onClick={() => setOpen(true)}
        className={cn("rounded-lg", className)}
      >
        {pending ? `${label}中…` : label}
      </Button>
      <Dialog open={open} onOpenChange={(o) => !pending && setOpen(o)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>{confirmTitle ?? `确认${label}？`}</DialogTitle>
            <DialogDescription>
              {confirmDescription ?? `此操作不可撤销，确定要${label}吗？`}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={pending}
              onClick={() => setOpen(false)}
            >
              返回
            </Button>
            <Button type="button" variant="destructive" disabled={pending} onClick={handleConfirm}>
              {pending ? `${label}中…` : (confirmLabel ?? `确认${label}`)}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  )
}

/** 详情页统一面包屑返回入口（← 返回列表 / 域 / 编码）。 */
export function B2Breadcrumb({
  backTo,
  domainLabel,
  code,
}: {
  backTo: string
  domainLabel: string
  code: string
}) {
  return (
    <div className="text-muted-foreground flex items-center gap-2 text-[13px]">
      <ArrowLeft className="size-3.5" />
      <Link to={backTo} className="hover:text-b2-accent hover:underline">
        返回列表
      </Link>
      <span>/</span>
      <span>{domainLabel}</span>
      <span>/</span>
      <span className="font-mono">{code}</span>
    </div>
  )
}

/** 详情页统一单据头（mono 编码/标题 + 状态徽章 + 副信息 + 右对齐操作按钮）。 */
export function B2DetailHeader({
  code,
  badge,
  subtitle,
  actions,
}: {
  code: string
  badge?: React.ReactNode
  subtitle?: React.ReactNode
  actions?: React.ReactNode
}) {
  return (
    <div className="flex flex-wrap items-center gap-3.5">
      <h1 className="font-mono text-[22px] font-bold tracking-tight">{code}</h1>
      {badge}
      {subtitle ? (
        <span className="text-muted-foreground font-mono text-sm">{subtitle}</span>
      ) : null}
      {actions ? <div className="ml-auto flex gap-2">{actions}</div> : null}
    </div>
  )
}

/** 详情页统一加载骨架屏。 */
export function B2DetailSkeleton({ cards = 8 }: { cards?: number }) {
  return (
    <div className="space-y-4">
      <div className="bg-muted h-6 w-1/3 animate-pulse rounded" />
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        {Array.from({ length: cards }).map((_, i) => (
          // biome-ignore lint/suspicious/noArrayIndexKey: 骨架占位
          <div key={i} className="bg-muted h-16 animate-pulse rounded-lg" />
        ))}
      </div>
    </div>
  )
}

/** 详情页统一错误面板。 */
export function B2ErrorCard({ message }: { message?: string }) {
  return (
    <div className="text-destructive rounded-xl border p-6 text-sm">
      加载失败：{message ?? "未知错误"}
    </div>
  )
}

/** 简单受控 state 包装（列定义依赖行内使用时避免组件污染）。 */
export function useLocal<T>(initial: T) {
  const [v, setV] = useState<T>(initial)
  return [v, setV] as const
}
