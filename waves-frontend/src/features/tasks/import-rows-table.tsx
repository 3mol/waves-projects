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
import type { RowStatus, TaskRow, TemplateColumn } from "@/lib/schemas/task"
import { RowImportLabels, RowPrecheckLabels } from "@/lib/schemas/task"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { DatasourceCombobox } from "./datasource-combobox"

/**
 * 导入表格双形态（导入对话框 / Dock 共用）：
 * - editable：数据准备（上传解析或手工填写），单元格可编辑，加/删行
 * - 只读进度：数据列来自行级明细 payload + 预检查状态 / 导入状态 / 失败原因三列
 */

export type EditableRow = { key: number; values: Record<string, string> }

// ---- editable 形态 ----

export function EditableRowsTable({
  columns,
  rows,
  onChange,
}: {
  columns: TemplateColumn[]
  rows: EditableRow[]
  onChange: (rows: EditableRow[]) => void
}) {
  function update(key: number, header: string, v: string) {
    onChange(rows.map((r) => (r.key === key ? { ...r, values: { ...r.values, [header]: v } } : r)))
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
      <Button
        variant="outline"
        size="sm"
        onClick={() => onChange([...rows, { key: Date.now(), values: {} }])}
      >
        <PlusIcon className="size-4" /> 加一行
      </Button>
    </div>
  )
}

// ---- 只读进度形态 ----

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
  return (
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
          {rows.map((row) => {
            const values = rowValues(row)
            return (
              <TableRow key={row.rowIndex} className={row.status === "SKIPPED" ? "bg-destructive/5" : undefined}>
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
              <TableCell colSpan={columns.length + 3} className="text-muted-foreground py-6 text-center text-sm">
                任务排队中，行数据解析后展示
              </TableCell>
            </TableRow>
          ) : null}
        </TableBody>
      </Table>
    </div>
  )
}
