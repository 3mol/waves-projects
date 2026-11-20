import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { type EditableRow, EditableRowsTable } from "@/features/tasks/import-rows-table"
import { importQuotaBatch } from "@/lib/api/transfer"
import type { TemplateColumn } from "@/lib/schemas/task"
import { parseImportBuffer } from "@/lib/xlsx"
import { useQueryClient } from "@tanstack/react-query"
import { ArrowLeftIcon, FileSpreadsheetIcon, Loader2Icon, UploadIcon } from "lucide-react"
import { useRef, useState } from "react"
import { toast } from "sonner"

/**
 * 配额批次导入（调拨计划专属，不走 sheet 框架——save 模型是逐行单发，
 * 与「按聚合分组批量」不匹配）：
 * - 数据来源：xlsx 上传（前端解析）或在线表格（默认示例行，支持 Excel 粘贴）
 * - 提交：按 transferPlanCode 分组，逐组调单批次端点（单聚合原子），
 *   importTaskCode 为幂等键；逐组结果展示（半成功合法），失败组可重试
 */

const QUOTA_COLUMNS: TemplateColumn[] = [
  {
    order: 1,
    header: "transferPlanCode",
    required: true,
    dataType: "TEXT",
    example: "TP-2026-001",
    dataSource: null,
    enumValues: null,
  },
  {
    order: 2,
    header: "toWarehouseCode",
    required: true,
    dataType: "TEXT",
    example: "WH-BJ-01",
    dataSource: null,
    enumValues: null,
  },
  {
    order: 3,
    header: "skuCode",
    required: true,
    dataType: "TEXT",
    example: "SKU-RED-XL",
    dataSource: null,
    enumValues: null,
  },
  {
    order: 4,
    header: "quantity",
    required: true,
    dataType: "NUMBER",
    example: "100",
    dataSource: null,
    enumValues: null,
  },
]

type GroupResult = {
  transferPlanCode: string
  status: "pending" | "running" | "success" | "failed"
  lineCount: number
  message?: string
}

export function QuotaImportDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const [dragging, setDragging] = useState(false)
  const [parsing, setParsing] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [rows, setRows] = useState<EditableRow[] | null>(null)
  const [fileName, setFileName] = useState<string | null>(null)
  const [results, setResults] = useState<GroupResult[] | null>(null)
  const fileInputRef = useRef<HTMLInputElement>(null)
  const queryClient = useQueryClient()

  function reset() {
    setRows(null)
    setFileName(null)
    setResults(null)
  }

  async function parseFile(file: File) {
    setParsing(true)
    try {
      const parsed = await parseImportBuffer(file, QUOTA_COLUMNS)
      setRows(parsed.map((r, i) => ({ key: i + 1, values: r })))
      setFileName(file.name)
      toast.success(`解析完成：${parsed.length} 行额度`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "文件解析失败")
    } finally {
      setParsing(false)
    }
  }

  /** 按 transferPlanCode 分组提交；importTaskCode 幂等键每次导入唯一（失败重试复用同键防止半重复）。 */
  async function submitAll() {
    if (!rows || rows.length === 0) return
    const groups = new Map<
      string,
      { toWarehouseCode: string; skuCode: string; quantity: number }[]
    >()
    for (const r of rows) {
      const planCode = (r.values.transferPlanCode ?? "").trim()
      const toWarehouse = (r.values.toWarehouseCode ?? "").trim()
      const sku = (r.values.skuCode ?? "").trim()
      const qty = Number(r.values.quantity)
      if (!planCode || !toWarehouse || !sku || !Number.isInteger(qty) || qty < 1) {
        toast.error("存在无效行（计划/目的仓/SKU 为空或数量非正整数），请修正后提交")
        return
      }
      const list = groups.get(planCode) ?? []
      list.push({ toWarehouseCode: toWarehouse, skuCode: sku, quantity: qty })
      groups.set(planCode, list)
    }

    const importTaskCode = `QUOTA-${Date.now()}`
    const initial: GroupResult[] = [...groups.entries()].map(([planCode, lines]) => ({
      transferPlanCode: planCode,
      status: "pending",
      lineCount: lines.length,
    }))
    setResults(initial)
    setSubmitting(true)

    for (let i = 0; i < initial.length; i++) {
      const planCode = initial[i].transferPlanCode
      setResults((prev) => prev?.map((r, j) => (j === i ? { ...r, status: "running" } : r)) ?? null)
      try {
        await importQuotaBatch(planCode, {
          importTaskCode,
          lines: groups.get(planCode) as {
            toWarehouseCode: string
            skuCode: string
            quantity: number
          }[],
        })
        setResults(
          (prev) => prev?.map((r, j) => (j === i ? { ...r, status: "success" } : r)) ?? null,
        )
      } catch (e) {
        setResults(
          (prev) =>
            prev?.map((r, j) =>
              j === i
                ? { ...r, status: "failed", message: e instanceof Error ? e.message : String(e) }
                : r,
            ) ?? null,
        )
      }
    }
    setSubmitting(false)
    await queryClient.invalidateQueries({ queryKey: ["transfer-plan"] })
  }

  const filledRows = (rows ?? []).filter((r) =>
    Object.values(r.values).some((v) => v.trim() !== ""),
  )

  return (
    <Dialog
      open={open}
      onOpenChange={(o) => {
        if (!o && !submitting) {
          onOpenChange(false)
          reset()
        }
      }}
    >
      <DialogContent className="flex max-h-[90vh] max-w-4xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>导入额度批次</DialogTitle>
          <DialogDescription>
            上传 xlsx 或在线填写（列：transferPlanCode / toWarehouseCode / skuCode / quantity）。
            按计划分组提交——单计划原子生效，计划间互不影响（半成功合法）；同键行自动合并求和。
          </DialogDescription>
        </DialogHeader>

        {rows === null ? (
          <div
            className={`flex flex-col items-center justify-center gap-3 rounded-lg border-2 border-dashed p-10 transition-colors ${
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
              const f = e.dataTransfer.files?.[0]
              if (!f) return
              if (!f.name.toLowerCase().endsWith(".xlsx")) {
                toast.error("仅支持 .xlsx 文件")
                return
              }
              parseFile(f)
            }}
          >
            <input
              ref={fileInputRef}
              type="file"
              accept=".xlsx"
              className="hidden"
              onChange={(e) => {
                const f = e.target.files?.[0]
                if (f) parseFile(f)
                e.target.value = ""
              }}
            />
            <UploadIcon className="text-muted-foreground size-8" />
            <p className="text-sm font-medium">拖拽 xlsx 到此处，或点击选择</p>
            <Button
              variant="outline"
              size="sm"
              disabled={parsing}
              onClick={() => fileInputRef.current?.click()}
            >
              {parsing ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
              选择文件
            </Button>
            <p className="text-muted-foreground text-xs">或</p>
            <Button
              size="sm"
              onClick={() => {
                setRows([
                  {
                    key: 1,
                    values: Object.fromEntries(QUOTA_COLUMNS.map((c) => [c.header, c.example])),
                  },
                ])
                setFileName(null)
              }}
            >
              在线填写
            </Button>
          </div>
        ) : results === null ? (
          <div className="space-y-3">
            <div className="text-muted-foreground flex items-center gap-2 text-sm">
              {fileName ? (
                <>
                  <FileSpreadsheetIcon className="size-4" /> {fileName} · {filledRows.length} 行
                </>
              ) : (
                <span>在线录入（首行为示例数据，可修改；支持从 Excel 复制粘贴）</span>
              )}
            </div>
            <EditableRowsTable columns={QUOTA_COLUMNS} rows={rows} onChange={setRows} />
            <div className="flex items-center justify-between">
              <Button variant="ghost" size="sm" disabled={submitting} onClick={() => reset()}>
                <ArrowLeftIcon className="size-4" /> 重新选择
              </Button>
              <Button
                size="sm"
                onClick={submitAll}
                disabled={submitting || filledRows.length === 0}
              >
                {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
                按计划分组导入（{new Set(filledRows.map((r) => r.values.transferPlanCode)).size}{" "}
                个计划 / {filledRows.length} 行）
              </Button>
            </div>
          </div>
        ) : (
          <div className="space-y-3">
            <p className="text-sm">
              导入完成：成功 {results.filter((r) => r.status === "success").length} / 失败{" "}
              {results.filter((r) => r.status === "failed").length} / 共 {results.length} 个计划
            </p>
            <div className="max-h-72 overflow-auto rounded-md border">
              <table className="w-full text-sm">
                <tbody>
                  {results.map((r) => (
                    <tr key={r.transferPlanCode} className="border-b last:border-b-0">
                      <td className="px-3 py-2 font-mono">{r.transferPlanCode}</td>
                      <td className="px-3 py-2 text-muted-foreground">{r.lineCount} 行</td>
                      <td
                        className={`px-3 py-2 ${
                          r.status === "success"
                            ? "text-green-600"
                            : r.status === "failed"
                              ? "text-destructive"
                              : "text-muted-foreground"
                        }`}
                      >
                        {r.status === "success"
                          ? "成功"
                          : r.status === "failed"
                            ? `失败：${r.message}`
                            : r.status}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="flex justify-end gap-2">
              <Button
                variant="outline"
                size="sm"
                disabled={submitting}
                onClick={() => {
                  setResults(null)
                  // 失败重试只保留失败组的行（成功组不再重复导入）
                  const failedPlans = new Set(
                    results.filter((r) => r.status === "failed").map((r) => r.transferPlanCode),
                  )
                  if (failedPlans.size > 0) {
                    setRows(
                      rows?.filter((r) =>
                        failedPlans.has((r.values.transferPlanCode ?? "").trim()),
                      ) ?? null,
                    )
                  }
                }}
              >
                仅重试失败计划
              </Button>
              <Button
                size="sm"
                disabled={submitting}
                onClick={() => {
                  onOpenChange(false)
                  reset()
                }}
              >
                完成
              </Button>
            </div>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
