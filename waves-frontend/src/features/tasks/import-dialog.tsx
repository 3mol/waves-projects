import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Progress } from "@/components/ui/progress"
import { createImportRows, createImportTask, taskResultUrl, templateFileUrl } from "@/lib/api/task"
import { useTask, useTaskRows, useTemplate, useTemplateList } from "@/lib/queries/use-task"
import type { TaskResponse, TaskRow, TemplateColumn } from "@/lib/schemas/task"
import { useQueryClient } from "@tanstack/react-query"
import { DownloadIcon, FileSpreadsheetIcon, Loader2Icon, PenLineIcon, UploadIcon } from "lucide-react"
import { useRef, useState } from "react"
import { toast } from "sonner"
import { EditableRowsTable, ProgressRowsTable, type EditableRow } from "./import-rows-table"

/**
 * 导入对话框：edit → progress → retry 循环。
 * - edit：上传 xlsx（点击按钮时直接上传创建任务）或在线填写；
 * - progress：只读表格 + 预检查/导入状态列轮询，任务异步执行；
 * - retry：终态后未成功的行进入编辑（成功行不重复导入），改完再走一遍流程。
 * 对话框随时可关，进度由全局 Dock 接管。
 */
export function ImportDialog({
  open,
  onOpenChange,
  defaultType,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  /** 由业务页指定的默认模板（如 "importer.goods.sku"）。 */
  defaultType?: string
}) {
  const [type, setType] = useState(defaultType ?? "")
  const [stage, setStage] = useState<
    { kind: "edit" } | { kind: "progress"; taskCode: string } | { kind: "retry"; taskCode: string }
  >({ kind: "edit" })

  const templates = useTemplateList()
  const descriptor = useTemplate(type || undefined)
  const queryClient = useQueryClient()

  /** 乐观预插任务列表：发起后 Dock 立即出现「等待调度」，≤2s 轮询用服务端真值覆盖。 */
  function primeTaskList(task: TaskResponse) {
    queryClient.setQueryData<TaskResponse[]>(["task", "list", "ALL"], (old) =>
      old ? [task, ...old] : [task],
    )
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-4xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>导入</DialogTitle>
          <DialogDescription>
            {stage.kind === "edit"
              ? "上传 xlsx 或在线填写，点击「预检查并导入」创建异步任务：先逐行预检查（表内唯一 / 数据源校验），全部通过才执行导入。"
              : stage.kind === "progress"
                ? "任务执行中（异步）——预检查结论与逐行导入状态实时展示；可关闭对话框，进度在右下角查看。"
                : "仅未成功的行进入编辑（已成功行不会重复导入），改完重新走预检查与导入。"}
          </DialogDescription>
        </DialogHeader>

        <div className="flex items-center gap-2">
          <select
            value={type}
            onChange={(e) => setType(e.target.value)}
            disabled={stage.kind !== "edit"}
            className="border-input bg-background h-9 rounded-md border px-3 text-sm disabled:opacity-60"
          >
            <option value="">选择模板…</option>
            {(templates.data ?? []).map((t) => (
              <option key={t.type} value={t.type}>
                {t.name}（{t.type}）
              </option>
            ))}
          </select>
          {type ? (
            <Button variant="outline" size="sm" asChild>
              <a href={templateFileUrl(type)} download>
                <DownloadIcon className="size-4" /> 下载模板
              </a>
            </Button>
          ) : null}
        </div>

        {stage.kind === "edit" ? (
          <EditStage
            type={type}
            columns={descriptor.data?.columns}
            onStarted={(task) => {
              primeTaskList(task)
              setStage({ kind: "progress", taskCode: task.taskCode })
            }}
          />
        ) : stage.kind === "progress" ? (
          <ProgressStage
            taskCode={stage.taskCode}
            columns={descriptor.data?.columns}
            onRetry={() => setStage({ kind: "retry", taskCode: stage.taskCode })}
            onRestart={() => setStage({ kind: "edit" })}
          />
        ) : (
          <RetryStage
            taskCode={stage.taskCode}
            type={type}
            columns={descriptor.data?.columns}
            onStarted={(task) => {
              primeTaskList(task)
              setStage({ kind: "progress", taskCode: task.taskCode })
            }}
          />
        )}
      </DialogContent>
    </Dialog>
  )
}

// ---- edit：数据准备 ----

function EditStage({
  type,
  columns,
  onStarted,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  onStarted: (task: TaskResponse) => void
}) {
  const [rows, setRows] = useState<EditableRow[]>(() => [{ key: 1, values: {} }])
  const [file, setFile] = useState<File | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const fileInputRef = useRef<HTMLInputElement>(null)

  /** 有任意内容的行才提交（全空行不进入任务，避免无谓的必填违规）。 */
  const filledRows = rows.filter((r) => Object.values(r.values).some((v) => v.trim()))

  async function start() {
    if (!type || submitting) return
    setSubmitting(true)
    try {
      const task = file
        ? await createImportTask(type, file)
        : await createImportRows(
            type,
            filledRows.map((r) => r.values),
          )
      toast.success(`导入任务已创建：${task.taskCode}，正在预检查…`)
      setFile(null)
      onStarted(task)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导入任务失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="space-y-3">
      <div className="flex flex-col items-center gap-3 rounded-md border border-dashed p-5">
        <input
          ref={fileInputRef}
          type="file"
          accept=".xlsx"
          className="hidden"
          onChange={(e) => {
            setFile(e.target.files?.[0] ?? null)
            e.target.value = ""
          }}
          disabled={!type || submitting}
        />
        <div className="flex items-center gap-3">
          <Button
            variant="outline"
            size="sm"
            disabled={!type || submitting}
            onClick={() => fileInputRef.current?.click()}
          >
            <UploadIcon className="size-4" /> {file ? "重新选择文件" : "上传 xlsx 文件"}
          </Button>
          {file ? (
            <span className="text-muted-foreground flex items-center gap-1 text-sm">
              <FileSpreadsheetIcon className="size-4" /> {file.name}
            </span>
          ) : null}
        </div>
        <p className="text-muted-foreground text-xs">
          或在下方表格直接填写；上传文件后以文件内容为准，预检查与导入在任务内一体执行
        </p>
      </div>

      {!file && columns ? (
        <EditableRowsTable columns={columns} rows={rows} onChange={setRows} />
      ) : null}

      <div className="flex justify-end">
        <Button size="sm" onClick={start} disabled={!type || submitting || (!file && filledRows.length === 0)}>
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          预检查并导入{file ? "" : `（${filledRows.length} 行）`}
        </Button>
      </div>
    </div>
  )
}

// ---- progress：只读进度 ----

function unfinishedRows(rows: TaskRow[] | undefined): TaskRow[] {
  return (rows ?? []).filter((r) => r.status !== "SUCCESS")
}

function ProgressStage({
  taskCode,
  columns,
  onRetry,
  onRestart,
}: {
  taskCode: string
  columns: TemplateColumn[] | undefined
  onRetry: () => void
  onRestart: () => void
}) {
  const task = useTask(taskCode)
  // 终态后停止行级轮询（缓存数据保留展示）
  const taskTerminal =
    task.data && !["PENDING", "RUNNING"].includes(task.data.status)
  const rows = useTaskRows(taskCode, !taskTerminal)

  const t = task.data
  const blockedByPrecheck = !!t?.errorMessage?.includes("预检查未过")
  const successCount = (rows.data ?? []).filter((r) => r.status === "SUCCESS").length
  const failedCount = (rows.data ?? []).filter(
    (r) => r.status === "FAILED" || r.status === "SKIPPED",
  ).length
  const pendingCount = (rows.data ?? []).length - successCount - failedCount
  const total = t?.totalRows ?? (rows.data ?? []).length
  const percent = total > 0 ? Math.round(((t?.processedRows ?? 0) / total) * 100) : 0

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-3">
        {t ? <TaskStatusBadge status={t.status} /> : null}
        <span className="text-muted-foreground font-mono text-sm">{taskCode}</span>
        {t && !taskTerminal ? (
          <span className="ml-auto flex items-center gap-2 text-sm">
            <Loader2Icon className="size-4 animate-spin" />
            {t.status === "PENDING" ? "等待调度…" : t.processedRows}/{total}
          </span>
        ) : null}
      </div>

      {total > 0 ? <Progress value={percent} /> : null}

      {t?.errorMessage ? (
        <p className="text-destructive rounded-md border border-destructive/30 bg-destructive/5 px-3 py-2 text-sm">
          {t.errorMessage}
        </p>
      ) : null}

      {taskTerminal && t ? (
        <div className="bg-muted/50 flex items-center gap-4 rounded-md px-3 py-2 text-sm">
          <span>
            共 {total} 行：成功 <strong className="text-green-600">{successCount}</strong>
            {failedCount > 0 ? (
              <>
                {" "}· 失败 <strong className="text-destructive">{failedCount}</strong>
              </>
            ) : null}
            {blockedByPrecheck && pendingCount > 0 ? ` · 未导入 ${pendingCount}` : null}
          </span>
          {t.outputFileUrl ? (
            <a
              href={taskResultUrl(taskCode)}
              className="text-primary ml-auto text-sm underline-offset-2 hover:underline"
            >
              下载结果文件
            </a>
          ) : null}
        </div>
      ) : null}

      {columns ? (
        <ProgressRowsTable
          columns={columns}
          rows={rows.data ?? []}
          blockedByPrecheck={blockedByPrecheck}
        />
      ) : (
        <p className="text-muted-foreground text-sm">模板加载中…</p>
      )}

      {taskTerminal && t ? (
        <div className="flex justify-end gap-2">
          {unfinishedRows(rows.data).length > 0 ? (
            <Button size="sm" onClick={onRetry}>
              <PenLineIcon className="size-4" /> 编辑失败行重新导入
            </Button>
          ) : null}
          <Button variant="outline" size="sm" onClick={onRestart}>
            再导一单
          </Button>
        </div>
      ) : null}
    </div>
  )
}

// ---- retry：失败行编辑重导 ----

function RetryStage({
  taskCode,
  type,
  columns,
  onStarted,
}: {
  taskCode: string
  type: string
  columns: TemplateColumn[] | undefined
  onStarted: (task: TaskResponse) => void
}) {
  // 终态任务的行明细一次性拉取（不轮询）
  const rows = useTaskRows(taskCode, true)
  const [edits, setEdits] = useState<Record<number, EditableRow> | null>(null)
  const [submitting, setSubmitting] = useState(false)

  // 首次拿到未成功行后初始化编辑态（行 key 用 rowIndex，稳定且便于 diff）；
  // 编辑后从 edits 取值（Object.values 按 number 键升序，行序不变）
  const retryRows: EditableRow[] = edits
    ? Object.values(edits)
    : unfinishedRows(rows.data).map((r) => {
        let values: Record<string, string> = {}
        if (r.payload) {
          try {
            values = JSON.parse(r.payload) as Record<string, string>
          } catch {
            values = {}
          }
        }
        return { key: r.rowIndex, values }
      })

  async function start() {
    if (!type || submitting || retryRows.length === 0) return
    setSubmitting(true)
    try {
      const task = await createImportRows(
        type,
        retryRows.map((r) => r.values),
      )
      toast.success(`重新导入任务已创建：${task.taskCode}，正在预检查…`)
      onStarted(task)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导入任务失败")
    } finally {
      setSubmitting(false)
    }
  }

  if (rows.isLoading || !columns) {
    return (
      <p className="text-muted-foreground flex items-center gap-2 text-sm">
        <Loader2Icon className="size-4 animate-spin" /> 正在加载失败行…
      </p>
    )
  }

  return (
    <div className="space-y-3">
      <p className="text-muted-foreground text-sm">
        共 {unfinishedRows(rows.data).length} 行未成功（含预检查未过与导入失败），已成功行不重复导入
      </p>
      <EditableRowsTable
        columns={columns}
        rows={retryRows}
        onChange={(next) =>
          setEdits(Object.fromEntries(next.map((r) => [r.key, r])) as Record<number, EditableRow>)
        }
      />
      <div className="flex justify-end">
        <Button size="sm" onClick={start} disabled={submitting || retryRows.length === 0}>
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          预检查并导入（{retryRows.length} 行）
        </Button>
      </div>
    </div>
  )
}
