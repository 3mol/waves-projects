import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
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
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { ReadOnlyRowsTable } from "@/features/tasks/import-rows-table"
import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { cancelTask, fetchTaskInput, taskInputUrl, taskResultUrl } from "@/lib/api/task"
import { useTaskList, useTemplate, useTemplateList } from "@/lib/queries/use-task"
import { type TaskCategory, TaskCategoryLabels, type TaskResponse } from "@/lib/schemas/task"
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

function TaskCenterPage() {
  const [category, setCategory] = useState<TaskCategory>()
  const { data, isLoading, error } = useTaskList(category)
  // 模板 type → 中文名映射（模板列展示「中文名（code）」，未注册模板回落 code）
  const templates = useTemplateList()
  const templateNames = new Map((templates.data ?? []).map((t) => [t.type, t.name]))
  const [importOpen, setImportOpen] = useState(false)
  const [exportOpen, setExportOpen] = useState(false)
  const [previewTask, setPreviewTask] = useState<TaskResponse | null>(null)
  const [cancelTarget, setCancelTarget] = useState<string | null>(null)
  const [cancelling, setCancelling] = useState(false)
  const queryClient = useQueryClient()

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
    <Card>
      <CardHeader className="flex flex-row items-center justify-between">
        <CardTitle>任务中心</CardTitle>
        <div className="flex items-center gap-2">
          <select
            value={category ?? ""}
            onChange={(e) => setCategory((e.target.value || undefined) as TaskCategory | undefined)}
            className="border-input bg-background h-9 rounded-md border px-3 text-sm"
          >
            <option value="">全部类型</option>
            <option value="IMPORT">导入</option>
            <option value="EXPORT">导出</option>
            <option value="BACKGROUND">后台任务</option>
          </select>
          <Button size="sm" variant="outline" onClick={() => setImportOpen(true)}>
            导入
          </Button>
          <Button size="sm" variant="outline" onClick={() => setExportOpen(true)}>
            导出
          </Button>
        </div>
      </CardHeader>
      <CardContent>
        {isLoading ? (
          <p className="text-sm text-muted-foreground">加载中…</p>
        ) : error ? (
          <p className="text-destructive text-sm">
            {error instanceof Error ? error.message : "加载失败（需启动 waves-task:8091）"}
          </p>
        ) : (data ?? []).length === 0 ? (
          <p className="text-sm text-muted-foreground">暂无任务。</p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>任务编码</TableHead>
                <TableHead>类型</TableHead>
                <TableHead>模板</TableHead>
                <TableHead>导入文件</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>进度</TableHead>
                <TableHead>失败行</TableHead>
                <TableHead>开始时间</TableHead>
                <TableHead>结束时间</TableHead>
                <TableHead>错误信息</TableHead>
                <TableHead className="w-28" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {(data ?? []).map((t) => (
                <TableRow key={t.taskCode}>
                  <TableCell className="font-mono">{t.taskCode}</TableCell>
                  <TableCell>{TaskCategoryLabels[t.category]}</TableCell>
                  <TableCell className="max-w-44 truncate text-xs" title={t.type}>
                    {templateNames.get(t.type)
                      ? `${templateNames.get(t.type)}（${t.type}）`
                      : t.type}
                  </TableCell>
                  <TableCell className="max-w-40 truncate text-xs">
                    {t.inputFileUrl ? (
                      // 点击文件名即下载（审计溯源），悬停提示
                      <a
                        href={taskInputUrl(t.taskCode)}
                        download
                        title={`下载 ${t.inputFileName ?? "导入文件"}`}
                        className="text-primary underline-offset-2 hover:underline"
                      >
                        {t.inputFileName ?? "-"}
                      </a>
                    ) : (
                      "-"
                    )}
                  </TableCell>
                  <TableCell>
                    <TaskStatusBadge status={t.status} />
                  </TableCell>
                  <TableCell>
                    {t.totalRows > 0 ? `${t.processedRows}/${t.totalRows}` : "-"}
                  </TableCell>
                  <TableCell>{t.failedRows > 0 ? t.failedRows : "-"}</TableCell>
                  <TableCell>{t.startedAt ? formatDateTime(t.startedAt) : "-"}</TableCell>
                  <TableCell>{t.finishedAt ? formatDateTime(t.finishedAt) : "-"}</TableCell>
                  <TableCell className="max-w-48 truncate text-xs" title={t.errorMessage ?? ""}>
                    {t.errorMessage ?? "-"}
                  </TableCell>
                  <TableCell>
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
                        <Button
                          variant="ghost"
                          size="icon"
                          title="取消任务"
                          className="text-destructive hover:bg-destructive/10 hover:text-destructive"
                          onClick={() => setCancelTarget(t.taskCode)}
                        >
                          <XIcon className="size-4" />
                        </Button>
                      ) : null}
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </CardContent>
      <ImportDialog open={importOpen} onOpenChange={setImportOpen} />
      <ExportDialog open={exportOpen} onOpenChange={setExportOpen} />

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
    </Card>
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
