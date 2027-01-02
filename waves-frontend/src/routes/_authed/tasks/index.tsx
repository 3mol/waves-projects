import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { B2PageHeader, B2Table, FilterChips, auditTimeColumn } from "@/features/common/b2"
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { ReadOnlyRowsTable } from "@/features/tasks/import-rows-table"
import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { cancelTask, fetchTaskInput, taskInputUrl, taskResultUrl } from "@/lib/api/task"
import { useTaskList, useTemplate, useTemplateList } from "@/lib/queries/use-task"
import {
  type TaskCategory,
  TaskCategoryLabels,
  type TaskResponse,
  type TaskStatus,
} from "@/lib/schemas/task"
import { formatDateTime } from "@/lib/utils"
import { type ParsedRow, parseImportBuffer } from "@/lib/xlsx"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { DownloadIcon, EyeIcon, Loader2Icon, XIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/tasks/")({
  component: TaskCenterPage,
})

const CATEGORY_FILTERS: { label: string; value?: TaskCategory }[] = [
  { label: "全部类型" },
  { label: "导入", value: "IMPORT" },
  { label: "导出", value: "EXPORT" },
  { label: "后台任务", value: "BACKGROUND" },
]

const STATUS_FILTERS: { label: string; value?: TaskStatus }[] = [
  { label: "全部状态" },
  { label: "等待中", value: "PENDING" },
  { label: "执行中", value: "RUNNING" },
  { label: "成功", value: "SUCCESS" },
  { label: "部分成功", value: "PARTIAL_SUCCESS" },
  { label: "失败", value: "FAILED" },
  { label: "已取消", value: "CANCELLED" },
]

function TaskCenterPage() {
  const [categoryIdx, setCategoryIdx] = useState(0)
  const [statusIdx, setStatusIdx] = useState(0)
  const category = CATEGORY_FILTERS[categoryIdx]?.value
  const status = STATUS_FILTERS[statusIdx]?.value

  const { data, isLoading, error } = useTaskList(category, status)
  // 模板 type → 中文名映射（模板列展示「中文名（code）」，未注册模板回落 code）
  const templates = useTemplateList()
  const templateNames = new Map((templates.data ?? []).map((t) => [t.type, t.name]))

  const [importOpen, setImportOpen] = useState(false)
  const [exportOpen, setExportOpen] = useState(false)
  const [previewTask, setPreviewTask] = useState<TaskResponse | null>(null)
  const [cancelTarget, setCancelTarget] = useState<string | null>(null)
  const [cancelling, setCancelling] = useState(false)
  const queryClient = useQueryClient()

  // JpaTaskRepository.findAll() 在 Postgres 更新后不保序，按编码降序使最新任务置顶
  const sortedTasks = [...(data ?? [])].sort((a, b) => b.taskCode.localeCompare(a.taskCode))

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: ["task"] })
  }

  async function confirmCancel() {
    if (!cancelTarget) return
    setCancelling(true)
    try {
      await cancelTask(cancelTarget)
      toast.success(`任务 ${cancelTarget} 已取消`)
      setCancelTarget(null)
      await refresh()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "取消失败")
    } finally {
      setCancelling(false)
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="任务中心"
        actions={
          <>
            <PermissionGate permission="task:export:create">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setExportOpen(true)}
              >
                导出
              </Button>
            </PermissionGate>
            <PermissionGate permission="task:import:create">
              <Button size="sm" className="rounded-lg" onClick={() => setImportOpen(true)}>
                导入
              </Button>
            </PermissionGate>
          </>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-2">
        <FilterChips
          items={CATEGORY_FILTERS.map((f) => f.label)}
          active={categoryIdx}
          onChange={setCategoryIdx}
        />
        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={statusIdx}
          onChange={setStatusIdx}
        />
      </div>

      <B2Table<TaskResponse>
        columns={[
          {
            key: "taskCode",
            header: "任务编码",
            cell: (t) => <span className="font-mono text-xs">{t.taskCode}</span>,
          },
          {
            key: "category",
            header: "类型",
            cell: (t) => TaskCategoryLabels[t.category] ?? t.category,
          },
          {
            key: "type",
            header: "模板",
            className: "max-w-44 truncate text-xs",
            cell: (t) => (
              <span title={t.type}>
                {templateNames.get(t.type) ? `${templateNames.get(t.type)}（${t.type}）` : t.type}
              </span>
            ),
          },
          {
            key: "inputFile",
            header: "导入文件",
            className: "max-w-40 truncate text-xs",
            cell: (t) =>
              t.inputFileUrl ? (
                <a
                  href={taskInputUrl(t.taskCode)}
                  download
                  title={`下载 ${t.inputFileName ?? "导入文件"}`}
                  className="text-primary underline-offset-2 hover:underline"
                >
                  {t.inputFileName ?? "-"}
                </a>
              ) : (
                "—"
              ),
          },
          {
            key: "status",
            header: "状态",
            cell: (t) => <TaskStatusBadge status={t.status} />,
          },
          {
            key: "progress",
            header: "进度",
            cell: (t) => (
              <span className="font-mono text-xs">
                {t.totalRows > 0 ? `${t.processedRows}/${t.totalRows}` : "—"}
              </span>
            ),
          },
          {
            key: "failedRows",
            header: "失败行",
            className: "text-right",
            cell: (t) =>
              t.failedRows > 0 ? (
                <span className="font-mono text-xs font-semibold text-red-600">{t.failedRows}</span>
              ) : (
                "—"
              ),
          },
          {
            key: "startedAt",
            header: "开始时间",
            cell: (t) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(t.startedAt)}
              </span>
            ),
          },
          {
            key: "finishedAt",
            header: "结束时间",
            cell: (t) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(t.finishedAt)}
              </span>
            ),
          },
          {
            key: "errorMessage",
            header: "错误信息",
            className: "max-w-48 truncate text-xs",
            cell: (t) => <span title={t.errorMessage ?? ""}>{t.errorMessage || "—"}</span>,
          },
          auditTimeColumn(),
          {
            key: "actions",
            header: "操作",
            className: "w-28",
            cell: (t) => (
              <div className="flex gap-1">
                {t.category === "IMPORT" && t.inputFileUrl ? (
                  <Button
                    variant="ghost"
                    size="icon"
                    title="预览导入文件"
                    onClick={() => setPreviewTask(t)}
                  >
                    <EyeIcon className="size-4" />
                  </Button>
                ) : null}
                {t.outputFileUrl ? (
                  <Button variant="ghost" size="icon" asChild title="下载结果">
                    <a href={taskResultUrl(t.taskCode)} download>
                      <DownloadIcon className="size-4" />
                    </a>
                  </Button>
                ) : null}
                {(t.status === "PENDING" || t.status === "RUNNING") &&
                t.category !== "BACKGROUND" ? (
                  <PermissionGate permission="task:job:cancel">
                    <Button
                      variant="ghost"
                      size="icon"
                      title="取消任务"
                      className="text-destructive hover:bg-destructive/10 hover:text-destructive"
                      onClick={() => setCancelTarget(t.taskCode)}
                    >
                      <XIcon className="size-4" />
                    </Button>
                  </PermissionGate>
                ) : null}
              </div>
            ),
          },
        ]}
        data={sortedTasks}
        loading={isLoading}
        error={error as Error | null}
        rowKey={(t) => t.taskCode}
        emptyText="暂无任务"
      />

      {importOpen ? <ImportDialog open onOpenChange={setImportOpen} /> : null}
      {exportOpen ? <ExportDialog open onOpenChange={setExportOpen} /> : null}

      {/* 导入文件预览：审计溯源——看到的就是当时上传的文件内容 */}
      <Dialog open={previewTask !== null} onOpenChange={(o) => !o && setPreviewTask(null)}>
        <DialogContent className="flex max-h-[90vh] max-w-4xl flex-col overflow-y-auto">
          <DialogHeader>
            <DialogTitle>导入文件预览</DialogTitle>
            <DialogDescription>
              {previewTask?.taskCode} · {previewTask?.inputFileName}（上传时的原始文件）
            </DialogDescription>
          </DialogHeader>
          {previewTask ? <InputPreviewBody task={previewTask} /> : null}
        </DialogContent>
      </Dialog>

      <Dialog
        open={cancelTarget !== null}
        onOpenChange={(o) => !cancelling && !o && setCancelTarget(null)}
      >
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>确认取消任务 {cancelTarget}？</DialogTitle>
            <DialogDescription>取消后该后台任务将终止执行且不可恢复。</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={cancelling}
              onClick={() => setCancelTarget(null)}
            >
              返回
            </Button>
            <Button
              type="button"
              variant="destructive"
              disabled={cancelling}
              onClick={confirmCancel}
            >
              {cancelling ? "取消中…" : "确认取消"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}

/** 拉取导入文件并按任务模板解析展示；模板加载失败或表头不符给出可下载的兜底提示。 */
function InputPreviewBody({ task }: { task: TaskResponse }) {
  const template = useTemplate(task.type)
  const [state, setState] = useState<
    | { phase: "loading" }
    | { phase: "rows"; rows: ParsedRow[] }
    | { phase: "error"; message: string }
  >({ phase: "loading" })
  const columns = template.data?.columns

  useEffect(() => {
    if (!columns) return
    let cancelled = false
    setState({ phase: "loading" })
    ;(async () => {
      try {
        const buffer = await fetchTaskInput(task.taskCode)
        const rows = await parseImportBuffer(buffer, columns)
        if (!cancelled) setState({ phase: "rows", rows })
      } catch (err) {
        if (!cancelled) {
          setState({
            phase: "error",
            message: err instanceof Error ? err.message : "文件解析失败，可下载后本地查看",
          })
        }
      }
    })()
    return () => {
      cancelled = true
    }
  }, [columns, task.taskCode])

  if (!columns || state.phase === "loading") {
    return (
      <p className="text-muted-foreground flex items-center gap-2 text-sm">
        <Loader2Icon className="size-4 animate-spin" /> 解析中…
      </p>
    )
  }
  if (state.phase === "error") {
    return (
      <div className="space-y-2">
        <p className="text-destructive text-sm">{state.message}</p>
        <a
          href={taskInputUrl(task.taskCode)}
          className="text-primary text-sm underline-offset-2 hover:underline"
        >
          下载文件后本地查看
        </a>
      </div>
    )
  }
  return <ReadOnlyRowsTable columns={columns} rows={state.rows} />
}
