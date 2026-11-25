import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { checkDatasourceExistence } from "@/lib/api/task"
import type { RowStatus, TaskRow, TemplateColumn } from "@/lib/schemas/task"
import { RowImportLabels, RowPrecheckLabels } from "@/lib/schemas/task"
import { ChevronLeftIcon, ChevronRightIcon, PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { DatasourceCombobox } from "./datasource-combobox"

/**
 * 导入表格组件族（导入对话框 / 任务列表预览共用）：
 * - EditableRowsTable：可编辑（分页 + Excel 粘贴回填 + 加/删行），单元格控件复用 DatasourceCombobox
 * - ReadOnlyRowsTable：纯展示 + 分页（第二步文件预览 / 任务列表预览）
 * - ProgressRowsTable：行级明细 + 状态列（只读进度形态）
 */

export type EditableRow = { key: number; values: Record<string, string> }

const PAGE_SIZE = 20

/** 兼容 EditableRow（.values）与 ParsedRow（自身即 map）两种行形状取值。 */
function valueOfRow(
  row: { values?: Record<string, string> } & Record<string, unknown>,
  header: string,
): string {
  const v = row.values ? row.values[header] : row[header]
  return (v as string | undefined) ?? ""
}

/**
 * 数据源列批量存在性与名称解析（在线表格/文件预览共用）：
 * 行数据变化后防抖 800ms，整列非空去重值一次存在性查询，
 * 返回 `invalidByColumn`（header → 不存在的值集合）与 `namesByColumn`（header → 编码→展示名映射）。
 * 批量校验失败不打扰录入（失焦单格 exact 与预检查兜底）。
 */
export function useDatasourceValidation(
  columns: TemplateColumn[],
  rows: Array<Record<string, unknown> & { values?: Record<string, string> }>,
): {
  invalidByColumn: Record<string, Set<string>>
  namesByColumn: Record<string, Map<string, string>>
} {
  const [state, setState] = useState<{
    invalidByColumn: Record<string, Set<string>>
    namesByColumn: Record<string, Map<string, string>>
  }>({ invalidByColumn: {}, namesByColumn: {} })
  const datasourceColumns = useMemo(
    () => columns.filter((c) => c.dataType === "DICT" && c.enumValues == null && c.dataSource),
    [columns],
  )
  // 校验输入指纹：各数据源列的非空去重值（值不变则不重查，避免编辑过程的重复请求）
  const fingerprintKey = datasourceColumns
    .map((c) => {
      const values = [
        ...new Set(rows.map((r) => valueOfRow(r, c.header).trim()).filter((v) => v !== "")),
      ].sort()
      return `${c.header}:${values.join(",")}`
    })
    .join("|")

  // biome-ignore lint/correctness/useExhaustiveDependencies: 行数据变化以 fingerprintKey 判等去抖，直接依赖 rows 会每次击键都触发请求
  useEffect(() => {
    if (datasourceColumns.length === 0) {
      setState({ invalidByColumn: {}, namesByColumn: {} })
      return
    }
    let cancelled = false
    const columnsToCheck = datasourceColumns
    const timer = setTimeout(async () => {
      const nextInvalid: Record<string, Set<string>> = {}
      const nextNames: Record<string, Map<string, string>> = {}
      for (const c of columnsToCheck) {
        const values = [
          ...new Set(rows.map((r) => valueOfRow(r, c.header).trim()).filter((v) => v !== "")),
        ]
        if (values.length === 0) continue
        try {
          const hits = await checkDatasourceExistence(c.dataSource as string, values)
          const missing = new Set(hits.filter((h) => !h.exists).map((h) => h.value))
          if (missing.size > 0) nextInvalid[c.header] = missing
          const nameMap = new Map<string, string>()
          for (const h of hits) {
            if (h.exists && h.name) nameMap.set(h.value, h.name)
          }
          if (nameMap.size > 0) nextNames[c.header] = nameMap
        } catch {
          // 批量校验失败静默跳过，不打扰录入
        }
      }
      if (!cancelled) {
        setState({ invalidByColumn: nextInvalid, namesByColumn: nextNames })
      }
    }, 800)
    return () => {
      cancelled = true
      clearTimeout(timer)
    }
    // rows 引用每次编辑都变，靠 fingerprintKey 判等去抖
  }, [fingerprintKey])

  return state
}

function useDatasourceExistence(
  columns: TemplateColumn[],
  rows: Array<Record<string, unknown> & { values?: Record<string, string> }>,
): Record<string, Set<string>> {
  return useDatasourceValidation(columns, rows).invalidByColumn
}

/** 分页导航（第 X / Y 页 + 前后翻页），共用小组件。 */
function Pagination({
  page,
  totalPages,
  onPage,
}: { page: number; totalPages: number; onPage: (p: number) => void }) {
  if (totalPages <= 1) return null
  return (
    <div className="text-muted-foreground flex items-center gap-2 text-sm">
      <Button
        variant="outline"
        size="icon"
        className="size-7"
        disabled={page === 0}
        onClick={() => onPage(page - 1)}
      >
        <ChevronLeftIcon className="size-4" />
      </Button>
      <span>
        第 {page + 1} / {totalPages} 页
      </span>
      <Button
        variant="outline"
        size="icon"
        className="size-7"
        disabled={page >= totalPages - 1}
        onClick={() => onPage(page + 1)}
      >
        <ChevronRightIcon className="size-4" />
      </Button>
    </div>
  )
}

function clampPage(page: number, totalPages: number): number {
  return Math.min(Math.max(0, page), Math.max(0, totalPages - 1))
}

// ---- 可编辑形态 ----

export function EditableRowsTable({
  columns,
  rows,
  onChange,
}: {
  columns: TemplateColumn[]
  rows: EditableRow[]
  onChange: (rows: EditableRow[]) => void
}) {
  const [page, setPage] = useState(0)
  const totalPages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE))
  const effectivePage = clampPage(page, totalPages)
  const invalidByColumn = useDatasourceExistence(columns, rows)

  useEffect(() => {
    setPage((p) => clampPage(p, Math.max(1, Math.ceil(rows.length / PAGE_SIZE))))
  }, [rows.length])

  const pageRows = rows.slice(effectivePage * PAGE_SIZE, (effectivePage + 1) * PAGE_SIZE)

  function update(key: number, header: string, v: string) {
    onChange(rows.map((r) => (r.key === key ? { ...r, values: { ...r.values, [header]: v } } : r)))
  }

  /** Excel 粘贴回填：TSV 拆行拆列，以聚焦单元格为锚点向右向下覆盖；超出行数自动追加。 */
  function handlePaste(e: React.ClipboardEvent, anchorKey: number, anchorHeader: string) {
    const text = e.clipboardData.getData("text/plain")
    if (!text.includes("\t") && !text.includes("\n")) return // 普通单值粘贴走默认行为
    e.preventDefault()
    const headers = columns.map((c) => c.header)
    const anchorCol = headers.indexOf(anchorHeader)
    if (anchorCol < 0) return

    const matrix = text
      .replace(/\r\n?/g, "\n")
      .split("\n")
      .filter((line, idx, arr) => !(line === "" && idx === arr.length - 1)) // 去尾空行
      .map((line) => line.split("\t"))

    const anchorRowIdx = rows.findIndex((r) => r.key === anchorKey)
    if (anchorRowIdx < 0) return
    const next = rows.map((r) => ({ ...r, values: { ...r.values } }))
    for (let dr = 0; dr < matrix.length; dr++) {
      const targetIdx = anchorRowIdx + dr
      if (targetIdx >= next.length) {
        next.push({ key: Date.now() + dr, values: {} })
      }
      for (let dc = 0; dc < matrix[dr].length; dc++) {
        const col = anchorCol + dc
        if (col >= headers.length) break
        next[targetIdx].values[headers[col]] = matrix[dr][dc]
      }
    }
    onChange(next)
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
            {pageRows.map((row) => (
              <TableRow key={row.key}>
                {columns.map((c) => (
                  <TableCell key={c.header} className="min-w-40 p-1.5">
                    <div onPaste={(e) => handlePaste(e, row.key, c.header)}>
                      <DatasourceCombobox
                        column={c}
                        value={row.values[c.header] ?? ""}
                        onChange={(v) => update(row.key, c.header, v)}
                        placeholder={c.example || undefined}
                        invalid={invalidByColumn[c.header]?.has(
                          (row.values[c.header] ?? "").trim(),
                        )}
                      />
                    </div>
                  </TableCell>
                ))}
                <TableCell className="p-1.5">
                  <Button
                    variant="ghost"
                    size="icon"
                    onClick={() => onChange(rows.filter((r) => r.key !== row.key))}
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
      <div className="flex items-center justify-between">
        <Button
          variant="outline"
          size="sm"
          onClick={() => {
            onChange([...rows, { key: Date.now(), values: {} }])
            setPage(totalPages - 1) // 加行落在末页
          }}
        >
          <PlusIcon className="size-4" /> 加一行（共 {rows.length} 行）
        </Button>
        <Pagination page={effectivePage} totalPages={totalPages} onPage={setPage} />
      </div>
    </div>
  )
}

// ---- 只读预览形态（第二步文件预览 / 任务列表预览） ----

export function ReadOnlyRowsTable({
  columns,
  rows,
  maxRowsVisible = 300,
}: {
  columns: TemplateColumn[]
  rows: Record<string, string>[]
  /** 预览行数上限（防超大文件卡死；提示截断）。 */
  maxRowsVisible?: number
}) {
  const [page, setPage] = useState(0)
  // 文件预览同样做数据源列批量存在性校验——不存在的值红字标出（尽早暴露，不等预检查）
  const invalidByColumn = useDatasourceExistence(columns, rows.slice(0, maxRowsVisible))
  const visible = rows.slice(0, maxRowsVisible)
  const totalPages = Math.max(1, Math.ceil(visible.length / PAGE_SIZE))
  const effectivePage = clampPage(page, totalPages)
  const pageRows = visible.slice(effectivePage * PAGE_SIZE, (effectivePage + 1) * PAGE_SIZE)

  if (rows.length === 0) {
    return (
      <p className="text-muted-foreground rounded-md border border-dashed py-6 text-center text-sm">
        没有数据行（模板示例行与空行不计入）
      </p>
    )
  }

  return (
    <div className="space-y-2">
      <div className="max-h-72 overflow-auto rounded-md border">
        <Table>
          <TableHeader>
            <TableRow>
              {columns.map((c) => (
                <TableHead key={c.header}>{c.header}</TableHead>
              ))}
            </TableRow>
          </TableHeader>
          <TableBody>
            {pageRows.map((row, i) => (
              // 只读预览行无稳定业务主键，行号即展示位置（行集合只读不变）
              // biome-ignore lint/suspicious/noArrayIndexKey: 只读预览表格的行没有稳定 id，行号即语义化的行位置
              <TableRow key={effectivePage * PAGE_SIZE + i}>
                {columns.map((c) => {
                  const value = row[c.header] ?? ""
                  const invalid = invalidByColumn[c.header]?.has(value.trim()) ?? false
                  return (
                    <TableCell
                      key={c.header}
                      className={`whitespace-nowrap ${invalid ? "text-destructive font-medium" : ""}`}
                      title={invalid ? `不存在: ${value}` : undefined}
                    >
                      {value}
                    </TableCell>
                  )
                })}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </div>
      <div className="flex items-center justify-between">
        <span className="text-muted-foreground text-sm">
          共 {rows.length} 行
          {rows.length > maxRowsVisible ? `（仅展示前 ${maxRowsVisible} 行）` : ""}
        </span>
        <Pagination page={effectivePage} totalPages={totalPages} onPage={setPage} />
      </div>
    </div>
  )
}

// ---- 行级明细形态（只读进度） ----

const precheckBadgeVariant: Record<RowStatus, "secondary" | "default" | "destructive" | "outline"> =
  {
    PENDING: "outline",
    CHECKED: "secondary",
    SKIPPED: "destructive",
    SUCCESS: "secondary",
    FAILED: "secondary",
  }

const importBadgeVariant: Record<RowStatus, "secondary" | "default" | "destructive" | "outline"> = {
  PENDING: "outline",
  CHECKED: "outline",
  SKIPPED: "secondary",
  SUCCESS: "default",
  FAILED: "destructive",
}

/** 行级明细的数据列：payload（header→value JSON）解析，解析失败回落 rowKey。 */
function rowValues(row: TaskRow): Record<string, string> {
  if (!row.payload) return {}
  try {
    return JSON.parse(row.payload) as Record<string, string>
  } catch {
    return {}
  }
}

export function ProgressRowsTable({
  columns,
  rows,
  /** 整单闸门触发（预检查未过）时，已检查但未执行的行展示「未导入」。 */
  blockedByPrecheck,
}: {
  columns: TemplateColumn[]
  rows: TaskRow[]
  blockedByPrecheck: boolean
}) {
  const [page, setPage] = useState(0)
  const totalPages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE))
  const effectivePage = clampPage(page, totalPages)
  const pageRows = useMemo(
    () => rows.slice(effectivePage * PAGE_SIZE, (effectivePage + 1) * PAGE_SIZE),
    [rows, effectivePage],
  )

  return (
    <div className="space-y-2">
      <div className="max-h-80 overflow-auto rounded-md border">
        <Table>
          <TableHeader>
            <TableRow>
              {columns.map((c) => (
                <TableHead key={c.header}>{c.header}</TableHead>
              ))}
              <TableHead>预检查状态</TableHead>
              <TableHead>导入状态</TableHead>
              <TableHead className="min-w-48">失败原因</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {pageRows.map((row) => {
              const values = rowValues(row)
              return (
                <TableRow
                  key={row.rowIndex}
                  className={row.status === "SKIPPED" ? "bg-destructive/5" : undefined}
                >
                  {columns.map((c) => (
                    <TableCell key={c.header} className="whitespace-nowrap">
                      {values[c.header] ?? ""}
                    </TableCell>
                  ))}
                  <TableCell>
                    <Badge variant={precheckBadgeVariant[row.status]}>
                      {RowPrecheckLabels[row.status]}
                    </Badge>
                  </TableCell>
                  <TableCell>
                    <Badge variant={importBadgeVariant[row.status]}>
                      {blockedByPrecheck && row.status === "CHECKED"
                        ? "未导入"
                        : RowImportLabels[row.status]}
                    </Badge>
                  </TableCell>
                  <TableCell className="text-destructive text-xs">
                    {row.errorMessage ?? "-"}
                  </TableCell>
                </TableRow>
              )
            })}
            {rows.length === 0 ? (
              <TableRow>
                <TableCell
                  colSpan={columns.length + 3}
                  className="text-muted-foreground py-6 text-center text-sm"
                >
                  任务排队中，行数据解析后展示
                </TableCell>
              </TableRow>
            ) : null}
          </TableBody>
        </Table>
      </div>
      <div className="flex items-center justify-end">
        <Pagination page={effectivePage} totalPages={totalPages} onPage={setPage} />
      </div>
    </div>
  )
}
