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
import { type SheetColumn, buildImportXlsx, parseImportSheetBuffer } from "@/lib/xlsx"
import { useQueryClient } from "@tanstack/react-query"
import {
  AlertTriangleIcon,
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
import { GlideImportSheet } from "./glide-import-sheet"
import { type EditableRow, ProgressRowsTable } from "./import-rows-table"

/**
 * 导入对话框：一步直达在线 Sheet（上传 xlsx 或在线填写统一进入 Glide 电子表格）→ 异步进度 → 失败行重导。
 * - 第一步：上传 xlsx（解析后直接进入可编辑 Sheet，多余列自动保留为自定义列）或「开始录入」；
 * - 第二步：在线 Sheet 支持框选、拖拽填充、Ctrl+C/V 超宽自动扩列、自由加自定义字段与远程字典检索；
 * - 提交：纯正未改动标准文件原样直传；否则由前端剥离自定义列后生成标准 xlsx 上传，审计链一致；
 * - progress 只读进度轮询；retry 直接在 Glide Sheet 中编辑失败行重导。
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

  const templates = useTemplateList(open)
  const descriptor = useTemplate(open && type ? type : undefined)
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
      {/* translate-none 真正清除 translate 属性（transform-none 清不掉 Tailwind v4 的独立 translate），
          否则 DialogContent 会成为 fixed 后代的 containing block，Glide 编辑器 portal 以视口为基准的定位整体偏移 */}
      <DialogContent className="inset-0 m-auto flex h-fit max-h-[92vh] max-w-5xl translate-none flex-col overflow-y-auto">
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
            onEnterSheet={(payload) =>
              setStage({
                kind: "sheet",
                origin: "fromFile",
                sourceFile: payload.file,
                rows: payload.rows,
                customColumns: payload.customColumns,
                extraHeaders: payload.extraHeaders,
                missingHeaders: payload.missingHeaders,
              })
            }
            onManual={() =>
              setStage({
                kind: "sheet",
                origin: "manual",
                rows: [],
                customColumns: [],
                extraHeaders: [],
                missingHeaders: [],
              })
            }
          />
        ) : null}

        {stage.kind === "sheet" ? (
          <SheetStage
            type={type}
            columns={columns}
            origin={stage.origin}
            sourceFile={stage.sourceFile}
            initialRows={stage.rows}
            initialCustomColumns={stage.customColumns}
            extraHeaders={stage.extraHeaders}
            missingHeaders={stage.missingHeaders}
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
  | {
      kind: "sheet"
      origin: "manual" | "fromFile"
      sourceFile?: File
      rows: EditableRow[]
      customColumns: SheetColumn[]
      extraHeaders: string[]
      missingHeaders: string[]
    }
  | { kind: "progress"; taskCode: string }
  | { kind: "retry"; taskCode: string }

function descriptionFor(stage: Stage): string {
  switch (stage.kind) {
    case "pick":
      return "选择导入方式：上传 xlsx（一步直达在线 Sheet，多余列自动保留）或 在线表格直接录入。"
    case "sheet":
      return "在线 Sheet 编辑（支持添加自定义辅助列、矩形框选、拖拽填充与 Excel 扩列粘贴）。提交时自动剥离非接口列。"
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
  onEnterSheet,
  onManual,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  onEnterSheet: (payload: {
    file: File
    rows: EditableRow[]
    customColumns: SheetColumn[]
    extraHeaders: string[]
    missingHeaders: string[]
  }) => void
  onManual: () => void
}) {
  const [dragging, setDragging] = useState(false)
  const [file, setFile] = useState<File | null>(null)
  const [parsing, setParsing] = useState(false)
  const fileInputRef = useRef<HTMLInputElement>(null)

  async function parseAndEnter(targetFile: File, tplColumns: TemplateColumn[]) {
    setParsing(true)
    try {
      const sheet = await parseImportSheetBuffer(targetFile, tplColumns)
      const customColumns = sheet.columns.filter((c) => c.kind === "custom")
      const rows: EditableRow[] = sheet.rows.map((r, i) => ({ key: i + 1, values: r }))
      const extraNote =
        sheet.extraHeaders.length > 0 ? `，保留 ${sheet.extraHeaders.length} 个自定义辅助列` : ""
      toast.success(`解析完成：${rows.length} 行数据${extraNote}`)
      onEnterSheet({
        file: targetFile,
        rows,
        customColumns,
        extraHeaders: sheet.extraHeaders,
        missingHeaders: sheet.missingHeaders,
      })
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "文件解析失败")
    } finally {
      setParsing(false)
    }
  }

  function pick(f: File | null) {
    if (!f) return
    if (!f.name.toLowerCase().endsWith(".xlsx")) {
      toast.error("仅支持 .xlsx 文件")
      return
    }
    setFile(f)
    if (columns) {
      void parseAndEnter(f, columns)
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
          disabled={parsing}
        />
        <UploadIcon className="text-muted-foreground size-8" />
        <p className="text-sm font-medium">xlsx 导入（直达在线 Sheet）</p>
        <p className="text-muted-foreground text-center text-xs">
          拖拽文件到此处，或点击选择；已选模板时立即进入在线表格，含多余列也不报错
        </p>
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={parsing}
          onClick={() => fileInputRef.current?.click()}
        >
          {parsing ? (
            <Loader2Icon className="size-4 animate-spin" />
          ) : (
            <FileSpreadsheetIcon className="size-4" />
          )}
          {file ? "重新选择文件" : "选择文件"}
        </Button>
        {file ? (
          <span className="text-muted-foreground flex items-center gap-1 text-sm">
            <FileSpreadsheetIcon className="size-4" /> {file.name}
          </span>
        ) : null}
        {file && !columns ? (
          <p className="text-muted-foreground text-xs">请先在上方选择导入模板</p>
        ) : null}
        {file ? (
          <Button
            type="button"
            size="sm"
            disabled={!type || parsing || !columns}
            onClick={() => {
              if (file && columns) void parseAndEnter(file, columns)
            }}
          >
            {parsing ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
            下一步（进入在线表格）
          </Button>
        ) : null}
      </div>

      <div className="flex flex-col items-center justify-center gap-3 rounded-lg border p-8">
        <KeyboardIcon className="text-muted-foreground size-8" />
        <p className="text-sm font-medium">在线表格录入</p>
        <p className="text-muted-foreground text-center text-xs">
          支持自由新增自定义列、框选填充与从 Excel 复制粘贴一片数据；提交时自动生成标准 xlsx
        </p>
        <Button type="button" size="sm" disabled={!type || !columns} onClick={onManual}>
          开始录入
        </Button>
      </div>
    </div>
  )
}

// ---- 第二步：统一在线 Sheet 编辑器 ----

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

function buildInitialManualRows(columns: TemplateColumn[] | undefined): EditableRow[] {
  const exampleRow: EditableRow = {
    key: 1,
    values: columns ? Object.fromEntries(columns.map((c) => [c.header, c.example])) : {},
  }
  const blanks: EditableRow[] = [2, 3, 4, 5].map((k) => ({ key: k, values: {} }))
  return [exampleRow, ...blanks]
}

function SheetStage({
  type,
  columns,
  origin,
  sourceFile,
  initialRows,
  initialCustomColumns,
  extraHeaders,
  missingHeaders,
  onStarted,
  onBack,
}: {
  type: string
  columns: TemplateColumn[] | undefined
  origin: "manual" | "fromFile"
  sourceFile?: File
  initialRows: EditableRow[]
  initialCustomColumns: SheetColumn[]
  extraHeaders: string[]
  missingHeaders: string[]
  onStarted: (task: TaskResponse) => void
  onBack: () => void
}) {
  const [rows, setRows] = useState<EditableRow[]>(() => {
    if (initialRows.length > 0) return initialRows
    if (origin === "manual") return buildInitialManualRows(columns)
    return [1, 2, 3, 4, 5].map((k) => ({ key: k, values: {} }))
  })
  const [customColumns, setCustomColumns] = useState<SheetColumn[]>(initialCustomColumns)
  const [dirty, setDirty] = useState(false)
  const [submitting, setSubmitting] = useState(false)

  if (!columns) {
    return <p className="text-muted-foreground text-sm">模板加载中…</p>
  }

  const validRows = filterExampleRows(
    rows.filter((r) => columns.some((c) => (r.values[c.header] ?? "").trim() !== "")),
    columns,
  )

  const canUploadRawFile =
    origin === "fromFile" &&
    sourceFile != null &&
    !dirty &&
    extraHeaders.length === 0 &&
    missingHeaders.length === 0

  async function start() {
    if (!type || !columns || submitting) return
    if (validRows.length === 0) {
      toast.error("没有可导入的数据行（示例行与空行不计入）")
      return
    }
    setSubmitting(true)
    try {
      const uploadFile = canUploadRawFile
        ? sourceFile
        : buildImportXlsx(
            validRows.map((r) => r.values),
            columns,
            sourceFile ? sourceFile.name : timestampName("在线录入"),
          )
      const task = await createImportTask(type, uploadFile)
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
      <div className="text-muted-foreground flex flex-wrap items-center justify-between gap-2 text-xs">
        <div className="flex items-center gap-2">
          {sourceFile ? (
            <>
              <FileSpreadsheetIcon className="size-4" />
              <span>
                {sourceFile.name} · {rows.length} 行
              </span>
            </>
          ) : (
            <span>在线表格录入（第 1 行为模板示例，修改或直接下方填数即可）</span>
          )}
        </div>
        {customColumns.length > 0 ? (
          <span className="text-primary">
            已保留 {customColumns.length} 个自定义字段（提交时自动剥离，仅上传标准接口列）
          </span>
        ) : null}
      </div>

      {missingHeaders.length > 0 ? (
        <div className="flex items-start gap-2 rounded-md border border-amber-500/40 bg-amber-500/10 px-3 py-2 text-xs text-amber-800 dark:text-amber-300">
          <AlertTriangleIcon className="mt-0.5 size-4 shrink-0" />
          <span>
            文件缺少模板接口字段：<strong>{missingHeaders.join("、")}</strong>
            。可直接在表格对应列补填，或点击自定义列的表头菜单「映射到接口字段」快速对齐。
          </span>
        </div>
      ) : null}

      <GlideImportSheet
        templateColumns={columns}
        rows={rows}
        onChange={(nextRows) => {
          setDirty(true)
          setRows(nextRows)
        }}
        customColumns={customColumns}
        onCustomColumnsChange={(nextCols) => {
          setDirty(true)
          setCustomColumns(nextCols)
        }}
      />

      <div className="flex items-center justify-between">
        <Button type="button" variant="ghost" size="sm" onClick={onBack}>
          <ArrowLeftIcon className="size-4" /> 上一步
        </Button>
        <Button
          type="button"
          size="sm"
          onClick={start}
          disabled={submitting || validRows.length === 0}
        >
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          {canUploadRawFile
            ? `预检查并导入（原文件 · ${validRows.length} 行）`
            : `预检查并导入（${validRows.length} 行）`}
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
            <Button type="button" size="sm" onClick={onRetry}>
              <PenLineIcon className="size-4" /> 编辑失败行重新导入
            </Button>
          ) : null}
          <Button type="button" variant="outline" size="sm" onClick={onRestart}>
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
      <GlideImportSheet templateColumns={columns} rows={retryRows} onChange={setEdited} />
      <div className="flex justify-end">
        <Button
          type="button"
          size="sm"
          onClick={start}
          disabled={submitting || retryRows.length === 0}
        >
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          预检查并导入（{retryRows.length} 行）
        </Button>
      </div>
    </div>
  )
}
