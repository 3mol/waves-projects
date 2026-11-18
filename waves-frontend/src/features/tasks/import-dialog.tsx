import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Progress } from "@/components/ui/progress"
import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { createImportTask, taskResultUrl, templateFileUrl } from "@/lib/api/task"
import { useTask, useTaskRows, useTemplate, useTemplateList } from "@/lib/queries/use-task"
import type { TaskResponse, TaskRow, TemplateColumn } from "@/lib/schemas/task"
import { type ParsedRow, buildImportXlsx, parseImportBuffer } from "@/lib/xlsx"
import { useQueryClient } from "@tanstack/react-query"
import {
  ArrowLeftIcon,
  DownloadIcon,
  FileSpreadsheetIcon,
  KeyboardIcon,
  Loader2Icon,
  PenLineIcon,
  UploadIcon,
} from "lucide-react"
import { useRef, useState } from "react"
import { toast } from "sonner"
import {
  type EditableRow,
  EditableRowsTable,
  ProgressRowsTable,
  ReadOnlyRowsTable,
} from "./import-rows-table"

/**
 * 导入对话框：两步式（方式选择 → 在线表格）→ 异步进度 → 失败行重导。
 * - 第一步：xlsx 导入（拖拽/点击上传）或 在线表格录入 二选一；
 * - 第二步：xlsx 来源为只读预览（可「转为表格编辑」），录入来源为可编辑表格（默认示例行）；
 * - 提交统一 multipart 上传 xlsx（文件导入直传原文件；录入/编辑/重导由前端生成）——
 *   任务的 inputFileUrl 永远是真实 xlsx，审计链一致；
 * - progress 只读进度轮询（对话框可关，全局 Dock 接管）；retry 编辑未成功行。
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
  const [stage, setStage] = useState<Stage>({ kind: "pick" })

  const templates = useTemplateList()
  const descriptor = useTemplate(type || undefined)
  const queryClient = useQueryClient()

  /** 乐观预插任务列表：发起后 Dock 立即出现「等待调度」，≤2s 轮询用服务端真值覆盖。 */
  function primeTaskList(task: TaskResponse) {
    queryClient.setQueryData<TaskResponse[]>(["task", "list", "ALL"], (old) =>
      old ? [task, ...old] : [task],
    )
  }

  function onStarted(task: TaskResponse) {
    primeTaskList(task)
    setStage({ kind: "progress", taskCode: task.taskCode })
  }

  const columns = descriptor.data?.columns
  const stageLocked = stage.kind !== "pick"

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-4xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>导入</DialogTitle>
          <DialogDescription>{descriptionFor(stage)}</DialogDescription>
        </DialogHeader>

        <div className="flex items-center gap-2">
          <select
            value={type}
            onChange={(e) => setType(e.target.value)}
            disabled={stageLocked}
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

        {stage.kind === "pick" ? (
          <PickStage
            type={type}
            columns={columns}
            onPreview={(file, rows) => setStage({ kind: "preview", file, rows })}
            onManual={() => setStage({ kind: "edit", origin: "manual", rows: [] })}
          />
        ) : null}

        {stage.kind === "preview" ? (
          <PreviewStage
            type={type}
            columns={columns}
            file={stage.file}
            rows={stage.rows}
            onStarted={onStarted}
            onConvertToEdit={() =>
              setStage({
                kind: "edit",
                origin: "fromFile",
                rows: stage.rows.map((r, i) => ({ key: i + 1, values: r })),
              })
            }
            onBack={() => setStage({ kind: "pick" })}
          />
        ) : null}

        {stage.kind === "edit" ? (
          <EditStage
            type={type}
            columns={columns}
            origin={stage.origin}
            initialRows={stage.rows}
            onStarted={onStarted}
            onBack={() => setStage({ kind: "pick" })}
          />
        ) : null}

        {stage.kind === "progress" ? (
          <ProgressStage
            taskCode={stage.taskCode}
            columns={columns}
            onRetry={() => setStage({ kind: "retry", taskCode: stage.taskCode })}
            onRestart={() => setStage({ kind: "pick" })}
          />
        ) : null}

        {stage.kind === "retry" ? (
          <RetryStage
            taskCode={stage.taskCode}
            type={type}
            columns={columns}
            onStarted={onStarted}
          />
        ) : null}
      </DialogContent>
    </Dialog>
  )
}

type Stage =
  | { kind: "pick" }
  | { kind: "preview"; file: File; rows: ParsedRow[] }
  | { kind: "edit"; origin: "manual" | "fromFile"; rows: EditableRow[] }
  | { kind: "progress"; taskCode: string }
  | { kind: "retry"; taskCode: string }

function descriptionFor(stage: Stage): string {
  switch (stage.kind) {
    case "pick":
      return "选择导入方式：上传 xlsx（先预览再导入，文件原样提交）或 在线表格录入（手动填写或粘贴）。"
    case "preview":
      return "文件内容预览（模板示例行与空行已忽略）。导入将原样上传此文件——预览的数据就是执行的数据。"
    case "edit":
      return "在线表格编辑（支持从 Excel 复制粘贴一片数据）。提交时生成 xlsx 文件上传，任务列表可回看。"
    case "progress":
      return "任务执行中（异步）——预检查结论与逐行导入状态实时展示；可关闭对话框，进度在右下角查看。"
    case "retry":
      return "仅未成功的行进入编辑（已成功行不会重复导入），改完重新走预检查与导入。"
  }
}

// ---- 第一步：方式选择 ----

function PickStage({
  type,
  columns,
  onPreview,
  onManual,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  onPreview: (file: File, rows: ParsedRow[]) => void
  onManual: () => void
}) {
  const [dragging, setDragging] = useState(false)
  const [file, setFile] = useState<File | null>(null)
  const [parsing, setParsing] = useState(false)
  const fileInputRef = useRef<HTMLInputElement>(null)

  function pick(f: File | null) {
    if (!f) return
    if (!f.name.toLowerCase().endsWith(".xlsx")) {
      toast.error("仅支持 .xlsx 文件")
      return
    }
    setFile(f)
  }

  async function next() {
    if (!file || !columns) return
    setParsing(true)
    try {
      const rows = await parseImportBuffer(file, columns)
      toast.success(`解析完成：${rows.length} 行数据（示例行与空行已忽略）`)
      onPreview(file, rows)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "文件解析失败")
    } finally {
      setParsing(false)
    }
  }

  return (
    <div className="grid gap-4 sm:grid-cols-2">
      <div
        className={`flex flex-col items-center justify-center gap-3 rounded-lg border-2 border-dashed p-8 transition-colors ${
          dragging ? "border-primary bg-primary/5" : "border-border"
        }`}
        onDragOver={(e) => {
          e.preventDefault()
          setDragging(true)
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={(e) => {
          e.preventDefault()
          setDragging(false)
          pick(e.dataTransfer.files?.[0] ?? null)
        }}
      >
        <input
          ref={fileInputRef}
          type="file"
          accept=".xlsx"
          className="hidden"
          onChange={(e) => {
            pick(e.target.files?.[0] ?? null)
            e.target.value = ""
          }}
          disabled={!type || parsing}
        />
        <UploadIcon className="text-muted-foreground size-8" />
        <p className="text-sm font-medium">xlsx 导入</p>
        <p className="text-muted-foreground text-center text-xs">
          拖拽文件到此处，或点击选择。确认后进入预览，导入时原样上传此文件
        </p>
        <Button
          variant="outline"
          size="sm"
          disabled={!type || parsing}
          onClick={() => fileInputRef.current?.click()}
        >
          <FileSpreadsheetIcon className="size-4" /> {file ? "重新选择文件" : "选择文件"}
        </Button>
        {file ? (
          <span className="text-muted-foreground flex items-center gap-1 text-sm">
            <FileSpreadsheetIcon className="size-4" /> {file.name}
          </span>
        ) : null}
        <Button size="sm" disabled={!type || !file || parsing || !columns} onClick={next}>
          {parsing ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          下一步（预览）
        </Button>
      </div>

      <div className="flex flex-col items-center justify-center gap-3 rounded-lg border p-8">
        <KeyboardIcon className="text-muted-foreground size-8" />
        <p className="text-sm font-medium">在线表格录入</p>
        <p className="text-muted-foreground text-center text-xs">
          手动填写（默认给示例数据），支持从 Excel 复制粘贴一片数据；提交时生成 xlsx 文件
        </p>
        <Button size="sm" disabled={!type || !columns} onClick={onManual}>
          开始录入
        </Button>
      </div>
    </div>
  )
}

// ---- 第二步：只读预览（xlsx 来源） ----

function PreviewStage({
  type,
  columns,
  file,
  rows,
  onStarted,
  onConvertToEdit,
  onBack,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  file: File
  rows: ParsedRow[]
  onStarted: (task: TaskResponse) => void
  onConvertToEdit: () => void
  onBack: () => void
}) {
  const [submitting, setSubmitting] = useState(false)

  async function start() {
    if (!type || submitting) return
    setSubmitting(true)
    try {
      const task = await createImportTask(type, file)
      toast.success(`导入任务已创建：${task.taskCode}，正在预检查…`)
      onStarted(task)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导入任务失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="space-y-3">
      <div className="text-muted-foreground flex items-center gap-2 text-sm">
        <FileSpreadsheetIcon className="size-4" />
        {file.name} · {rows.length} 行
      </div>
      {columns ? <ReadOnlyRowsTable columns={columns} rows={rows} /> : null}
      <div className="flex items-center justify-between">
        <Button variant="ghost" size="sm" onClick={onBack}>
          <ArrowLeftIcon className="size-4" /> 上一步
        </Button>
        <div className="flex gap-2">
          <Button variant="outline" size="sm" onClick={onConvertToEdit}>
            <PenLineIcon className="size-4" /> 转为表格编辑
          </Button>
          <Button size="sm" onClick={start} disabled={submitting || rows.length === 0}>
            {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
            预检查并导入（上传原文件）
          </Button>
        </div>
      </div>
      <p className="text-muted-foreground text-xs">
        转为表格编辑后将以编辑结果生成新的 xlsx 提交，不再使用原文件
      </p>
    </div>
  )
}

// ---- 第二步：可编辑表格（录入 / 从文件转入） ----

/** 提交前过滤与模板 example 全等的行（对齐后端 isExampleRow 跳过语义，双保险）。 */
function filterExampleRows(rows: EditableRow[], columns: TemplateColumn[]): EditableRow[] {
  const exampleCols = columns.filter((c) => c.example.length > 0)
  if (exampleCols.length === 0) return rows
  return rows.filter(
    (r) => !exampleCols.every((c) => (r.values[c.header] ?? "").trim() === c.example),
  )
}

function timestampName(prefix: string): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  const ts = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}${pad(now.getHours())}${pad(now.getMinutes())}`
  return `${prefix}-${ts}.xlsx`
}

function EditStage({
  type,
  columns,
  origin,
  initialRows,
  onStarted,
  onBack,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  origin: "manual" | "fromFile"
  initialRows: EditableRow[]
  onStarted: (task: TaskResponse) => void
  onBack: () => void
}) {
  // 手动录入初始给一行示例数据（各列 example），让用户直观看到填写格式
  const [rows, setRows] = useState<EditableRow[]>(() =>
    initialRows.length > 0
      ? initialRows
      : columns
        ? [{ key: 1, values: Object.fromEntries(columns.map((c) => [c.header, c.example])) }]
        : [{ key: 1, values: {} }],
  )
  const [submitting, setSubmitting] = useState(false)

  async function start() {
    if (!type || !columns || submitting) return
    const filled = filterExampleRows(
      rows.filter((r) => Object.values(r.values).some((v) => v.trim())),
      columns,
    )
    if (filled.length === 0) {
      toast.error("没有可导入的数据行（示例行与空行不计入）")
      return
    }
    setSubmitting(true)
    try {
      const file = buildImportXlsx(
        filled.map((r) => r.values),
        columns,
        timestampName("在线录入"),
      )
      const task = await createImportTask(type, file)
      toast.success(`导入任务已创建：${task.taskCode}，正在预检查…`)
      onStarted(task)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导入任务失败")
    } finally {
      setSubmitting(false)
    }
  }

  if (!columns) {
    return <p className="text-muted-foreground text-sm">模板加载中…</p>
  }

  return (
    <div className="space-y-3">
      <p className="text-muted-foreground text-sm">
        {origin === "fromFile"
          ? "已带入文件数据，可直接编辑"
          : "手动录入（首行为示例数据，可修改）"}
        ，支持从 Excel 复制后直接粘贴一片数据
      </p>
      <EditableRowsTable columns={columns} rows={rows} onChange={setRows} />
      <div className="flex items-center justify-between">
        <Button variant="ghost" size="sm" onClick={onBack}>
          <ArrowLeftIcon className="size-4" /> 上一步
        </Button>
        <Button size="sm" onClick={start} disabled={submitting}>
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          预检查并导入（
          {
            filterExampleRows(
              rows.filter((r) => Object.values(r.values).some((v) => v.trim())),
              columns,
            ).length
          }{" "}
          行）
        </Button>
      </div>
    </div>
  )
}

// ---- progress：只读进度（沿用） ----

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
  const taskTerminal = task.data && !["PENDING", "RUNNING"].includes(task.data.status)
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
                {" "}
                · 失败 <strong className="text-destructive">{failedCount}</strong>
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
  const [edited, setEdited] = useState<EditableRow[] | null>(null)
  const [submitting, setSubmitting] = useState(false)

  // 未编辑过时从行级明细初始化（行 key 用 rowIndex，稳定）；一旦编辑则以编辑态为准
  const retryRows: EditableRow[] =
    edited ??
    unfinishedRows(rows.data).map((r) => {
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
    if (!type || !columns || submitting || retryRows.length === 0) return
    setSubmitting(true)
    try {
      // 重导生成新文件上传（统一 multipart 通道，任务列表可回看重导内容）
      const file = buildImportXlsx(
        retryRows.map((r) => r.values),
        columns,
        `重导-${taskCode}.xlsx`,
      )
      const task = await createImportTask(type, file)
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
      <EditableRowsTable columns={columns} rows={retryRows} onChange={setEdited} />
      <div className="flex justify-end">
        <Button size="sm" onClick={start} disabled={submitting || retryRows.length === 0}>
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          预检查并导入（{retryRows.length} 行）
        </Button>
      </div>
    </div>
  )
}
