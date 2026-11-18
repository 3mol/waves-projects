import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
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
import { createImportRows, createImportTask, templateFileUrl } from "@/lib/api/task"
import { useTemplate, useTemplateList } from "@/lib/queries/use-task"
import type { TemplateColumn } from "@/lib/schemas/task"
import { useQueryClient } from "@tanstack/react-query"
import { DownloadIcon, Loader2Icon, PlusIcon, Trash2Icon, UploadIcon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"
import { DatasourceCombobox } from "./datasource-combobox"

/**
 * 导入对话框：两种方式（设计 §5）。
 * - 文件导入：下载模板 → 线下填写 → 上传 xlsx（multipart）
 * - 表格录入：按 descriptor 渲染可编辑表格，DICT 列下拉搜索，提交 JSON 行
 *   （POST /api/task/import-rows，复用服务端任务管线与结果文件）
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
  const [tab, setTab] = useState<"file" | "grid">("file")
  const [submitting, setSubmitting] = useState(false)
  const queryClient = useQueryClient()

  const templates = useTemplateList()
  const descriptor = useTemplate(type || undefined)

  async function invalidate() {
    await queryClient.invalidateQueries({ queryKey: ["task"] })
  }

  async function handleFileUpload(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (!file || !type) return
    setSubmitting(true)
    try {
      const task = await createImportTask(type, file)
      toast.success(`导入任务已创建：${task.taskCode}`)
      onOpenChange(false)
      await invalidate()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导入任务失败")
    } finally {
      setSubmitting(false)
      e.target.value = ""
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-3xl">
        <DialogHeader>
          <DialogTitle>导入</DialogTitle>
          <DialogDescription>
            选择模板后下载/录入，导入将创建异步任务，可在任务中心查看进度与结果。
          </DialogDescription>
        </DialogHeader>

        <div className="flex items-center gap-2">
          <select
            value={type}
            onChange={(e) => setType(e.target.value)}
            className="border-input bg-background h-9 rounded-md border px-3 text-sm"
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
          <div className="ml-auto flex rounded-md border p-0.5 text-sm">
            <button
              type="button"
              className={`rounded px-3 py-1 ${tab === "file" ? "bg-accent" : ""}`}
              onClick={() => setTab("file")}
            >
              文件导入
            </button>
            <button
              type="button"
              className={`rounded px-3 py-1 ${tab === "grid" ? "bg-accent" : ""}`}
              onClick={() => setTab("grid")}
            >
              表格录入
            </button>
          </div>
        </div>

        {tab === "file" ? (
          <FileImport type={type} submitting={submitting} onUpload={handleFileUpload} />
        ) : descriptor.data ? (
          <GridImport
            columns={descriptor.data.columns}
            submitting={submitting}
            setSubmitting={setSubmitting}
            type={descriptor.data.type}
            onDone={async () => {
              onOpenChange(false)
              await invalidate()
            }}
          />
        ) : (
          <p className="text-sm text-muted-foreground">请先选择模板。</p>
        )}
      </DialogContent>
    </Dialog>
  )
}

function FileImport({
  type,
  submitting,
  onUpload,
}: {
  type: string
  submitting: boolean
  onUpload: (e: React.ChangeEvent<HTMLInputElement>) => void
}) {
  return (
    <div className="flex flex-col items-center gap-3 rounded-md border border-dashed p-8">
      <UploadIcon className="text-muted-foreground size-8" />
      <p className="text-sm text-muted-foreground">
        先「下载模板」线下填写（第二行为示例行，可保留），再选择文件上传
      </p>
      <label className="inline-flex cursor-pointer items-center gap-2">
        <input
          type="file"
          accept=".xlsx"
          className="hidden"
          onChange={onUpload}
          disabled={!type || submitting}
        />
        <span className="border-input bg-background inline-flex h-9 items-center rounded-md border px-4 text-sm font-medium disabled:opacity-50">
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          选择 xlsx 文件
        </span>
      </label>
    </div>
  )
}

type GridRow = { key: number; values: Record<string, string> }

function GridImport({
  columns,
  type,
  submitting,
  setSubmitting,
  onDone,
}: {
  columns: TemplateColumn[]
  type: string
  submitting: boolean
  setSubmitting: (v: boolean) => void
  onDone: () => Promise<void>
}) {
  const [rows, setRows] = useState<GridRow[]>(() => [{ key: 1, values: {} }])

  function update(key: number, header: string, v: string) {
    setRows((rs) =>
      rs.map((r) => (r.key === key ? { ...r, values: { ...r.values, [header]: v } } : r)),
    )
  }

  function missingRequired(row: GridRow): string[] {
    return columns
      .filter((c) => c.required && !(row.values[c.header] ?? "").trim())
      .map((c) => c.header)
  }

  async function submit() {
    const dataRows = rows.map((r) => r.values)
    if (dataRows.length === 0) return
    const missing = rows.flatMap(missingRequired)
    if (missing.length > 0) {
      toast.error(`存在必填字段未填写：${[...new Set(missing)].join("、")}`)
      return
    }
    setSubmitting(true)
    try {
      const task = await createImportRows(type, dataRows)
      toast.success(`导入任务已创建：${task.taskCode}`)
      await onDone()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "提交失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="space-y-2">
      <div className="max-h-72 overflow-auto rounded-md border">
        <Table>
          <TableHeader>
            <TableRow>
              {columns.map((c) => (
                <TableHead key={c.header}>
                  {c.header}
                  {c.required ? <span className="text-destructive ml-0.5">*</span> : null}
                </TableHead>
              ))}
              <TableHead className="w-10" />
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map((row) => (
              <TableRow key={row.key}>
                {columns.map((c) => (
                  <TableCell key={c.header} className="min-w-40 p-1.5">
                    <DatasourceCombobox
                      column={c}
                      value={row.values[c.header] ?? ""}
                      onChange={(v) => update(row.key, c.header, v)}
                      placeholder={c.example || undefined}
                    />
                  </TableCell>
                ))}
                <TableCell className="p-1.5">
                  <Button
                    variant="ghost"
                    size="icon"
                    onClick={() => setRows((rs) => rs.filter((r) => r.key !== row.key))}
                    disabled={rows.length === 1}
                  >
                    <Trash2Icon className="size-4" />
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <div className="flex justify-between">
        <Button
          variant="outline"
          size="sm"
          onClick={() => setRows((rs) => [...rs, { key: Date.now(), values: {} }])}
        >
          <PlusIcon className="size-4" /> 加一行
        </Button>
        <Button size="sm" onClick={submit} disabled={submitting}>
          {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
          提交导入（{rows.length} 行）
        </Button>
      </div>
    </div>
  )
}
