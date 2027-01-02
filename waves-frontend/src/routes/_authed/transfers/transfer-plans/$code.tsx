import { Button } from "@/components/ui/button"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { B2Badge, ConfirmActionButton, InfoCard, SectionTitle } from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import {
  cancelTransferPlan,
  finishTransferPlan,
  removeQuotaBatch,
  submitTransferPlan,
} from "@/lib/api/transfer"
import { useQuotaRemaining, useTransferPlan } from "@/lib/queries/use-transfer"
import { TransferPlanStatusLabels } from "@/lib/schemas/common"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft, Trash2Icon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/transfers/transfer-plans/$code")({
  component: TransferPlanDetailPage,
})

function TransferPlanDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useTransferPlan(code)
  const remaining = useQuotaRemaining(data && data.status !== "CANCELLED" ? code : undefined)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["transfer-plan"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) {
    return (
      <div className="space-y-4">
        <div className="bg-muted h-6 w-1/3 animate-pulse rounded" />
        <div className="grid grid-cols-4 gap-3">
          {Array.from({ length: 8 }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架占位
            <div key={i} className="bg-muted h-16 animate-pulse rounded-lg" />
          ))}
        </div>
      </div>
    )
  }

  if (error || !data) {
    return (
      <div className="text-destructive rounded-xl border p-6 text-sm">
        加载失败：{error?.message ?? "未知错误"}
      </div>
    )
  }

  const status = data.status
  const canSubmit = status === "DRAFT"
  const canFinish = status === "SUBMITTED" || status === "PERFORMING"
  const canCancel = status === "DRAFT" || status === "SUBMITTED"

  return (
    <div className="space-y-5">
      {/* 面包屑即返回入口 */}
      <div className="text-muted-foreground flex items-center gap-2 text-[13px]">
        <ArrowLeft className="size-3.5" />
        <Link to="/transfers/transfer-plans" className="hover:text-b2-accent hover:underline">
          返回列表
        </Link>
        <span>/</span>
        <span>调拨计划</span>
        <span>/</span>
        <span className="font-mono">{code}</span>
      </div>

      {/* 单据头 */}
      <div className="flex items-center gap-3.5">
        <h1 className="font-mono text-[22px] font-bold tracking-tight">{code}</h1>
        <B2Badge status={status} labels={TransferPlanStatusLabels} />
        <span className="text-muted-foreground font-mono text-sm">
          {data.batches.length} 个额度批次
        </span>
        <div className="ml-auto flex gap-2">
          {canSubmit && (
            <Button
              size="sm"
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => run("提交", () => submitTransferPlan(code))}
            >
              {pending === "提交" ? "提交中…" : "提交"}
            </Button>
          )}
          {canFinish && (
            <Button
              size="sm"
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => run("完结", () => finishTransferPlan(code))}
            >
              {pending === "完结" ? "完结中…" : "完结"}
            </Button>
          )}
          {canCancel && (
            <ConfirmActionButton
              label="取消"
              pending={pending === "取消"}
              disabled={pending !== null}
              confirmTitle={`确认取消调拨计划 ${code}？`}
              confirmDescription="取消后该调拨计划将不可恢复。"
              onConfirm={() => run("取消", () => cancelTransferPlan(code))}
            />
          )}
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="状态">
          <B2Badge status={status} labels={TransferPlanStatusLabels} />
        </InfoCard>
        <InfoCard label="额度批次">{data.batches.length} 批</InfoCard>
        <InfoCard label="额度行数">
          {data.batches.reduce((acc, b) => acc + b.lines.length, 0) || "—"}
        </InfoCard>
        <InfoCard label="备注">{data.remark || "—"}</InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      {/* 额度批次 */}
      <SectionTitle note={`${data.batches.length} 批次 · 修正额度=追加批次或删除未占用批次`}>
        额度批次
      </SectionTitle>
      <div className="overflow-hidden rounded-xl border border-b2-line">
        <Table>
          <TableHeader>
            <TableRow className="bg-b2-paper hover:bg-b2-paper">
              <TableHead className="px-4 py-2.5 text-xs font-semibold">批次</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">导入任务号</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">目的仓</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">SKU</TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">数量</TableHead>
              <TableHead className="w-12 px-4 py-2.5" />
            </TableRow>
          </TableHeader>
          <TableBody>
            {data.batches.flatMap((b) =>
              b.lines.map((line, i) => (
                <TableRow key={`${b.batchCode}-${line.skuCode}-${i}`}>
                  <TableCell className="px-4 py-3 font-mono text-xs">
                    {i === 0 ? b.batchCode : ""}
                  </TableCell>
                  <TableCell className="px-4 py-3 font-mono text-xs">
                    {i === 0 ? b.importTaskCode : ""}
                  </TableCell>
                  <TableCell className="px-4 py-3 font-mono text-xs">
                    {line.toWarehouseCode}
                  </TableCell>
                  <TableCell className="px-4 py-3 font-mono text-xs">{line.skuCode}</TableCell>
                  <TableCell className="px-4 py-3 text-right font-mono">{line.quantity}</TableCell>
                  <TableCell className="px-4 py-3">
                    {i === 0 && (
                      <Button
                        variant="ghost"
                        size="icon"
                        title="删除该批次（守恒守卫：删除后各键余量须仍覆盖活跃占用）"
                        disabled={pending !== null}
                        onClick={() =>
                          run(`删除批次 ${b.batchCode}`, () => removeQuotaBatch(code, b.batchCode))
                        }
                      >
                        <Trash2Icon className="size-4" />
                      </Button>
                    )}
                  </TableCell>
                </TableRow>
              )),
            )}
            {data.batches.length === 0 && (
              <TableRow>
                <TableCell colSpan={6} className="text-muted-foreground p-8 text-center text-sm">
                  暂无额度批次（列表页「导入额度」可添加）
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </div>

      {/* 余量 */}
      <SectionTitle note="余量 = Σ批次额度 − Σ活跃占用，实时计算">
        余量（目的仓 × SKU）
      </SectionTitle>
      <div className="overflow-hidden rounded-xl border border-b2-line">
        <Table>
          <TableHeader>
            <TableRow className="bg-b2-paper hover:bg-b2-paper">
              <TableHead className="px-4 py-2.5 text-xs font-semibold">目的仓</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">SKU</TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">余量</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {(remaining.data ?? []).map((r) => (
              <TableRow key={`${r.toWarehouseCode}-${r.skuCode}`}>
                <TableCell className="px-4 py-3 font-mono text-xs">{r.toWarehouseCode}</TableCell>
                <TableCell className="px-4 py-3 font-mono text-xs">{r.skuCode}</TableCell>
                <TableCell className="px-4 py-3 text-right font-mono font-medium">
                  {r.remaining}
                </TableCell>
              </TableRow>
            ))}
            {(remaining.data ?? []).length === 0 && (
              <TableRow>
                <TableCell colSpan={3} className="text-muted-foreground p-8 text-center text-sm">
                  暂无余量数据（先导入额度批次）
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </div>
    </div>
  )
}
