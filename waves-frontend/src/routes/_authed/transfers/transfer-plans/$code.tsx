import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ApiError } from "@/lib/api/client"
import {
  cancelTransferPlan,
  finishTransferPlan,
  removeQuotaBatch,
  submitTransferPlan,
} from "@/lib/api/transfer"
import { useQuotaRemaining, useTransferPlan } from "@/lib/queries/use-transfer"
import { TransferPlanStatusLabels } from "@/lib/schemas/common"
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
      <Card>
        <CardHeader>
          <Skeleton className="h-6 w-1/3" />
        </CardHeader>
        <CardContent>
          {Array.from({ length: 4 }).map((_, i) => (
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行
            <Skeleton key={i} className="mb-3 h-5 w-full" />
          ))}
        </CardContent>
      </Card>
    )
  }

  if (error || !data) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>调拨计划详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  const canSubmit = data.status === "DRAFT"
  const canFinish = data.status === "SUBMITTED" || data.status === "PERFORMING"
  const canCancel = data.status === "DRAFT" || data.status === "SUBMITTED"

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/transfers/transfer-plans">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.transferPlanCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <StatusBadge value={data.status} labelMap={TransferPlanStatusLabels} />
              <span>{data.batches.length} 个额度批次</span>
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {canSubmit && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("提交", () => submitTransferPlan(code))}
              >
                {pending === "提交" ? "提交中…" : "提交"}
              </Button>
            )}
            {canFinish && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("完结", () => finishTransferPlan(code))}
              >
                {pending === "完结" ? "完结中…" : "完结"}
              </Button>
            )}
            {canCancel && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("取消", () => cancelTransferPlan(code))}
              >
                {pending === "取消" ? "取消中…" : "取消"}
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          {data.remark && <p className="text-muted-foreground mb-4 text-sm">备注：{data.remark}</p>}

          <h3 className="mb-2 font-medium">额度批次（{data.batches.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>批次</TableHead>
                <TableHead>导入任务号</TableHead>
                <TableHead>目的仓</TableHead>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">数量</TableHead>
                <TableHead className="w-10" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.batches.flatMap((b) =>
                b.lines.map((line, i) => (
                  <TableRow key={`${b.batchCode}-${line.skuCode}-${i}`}>
                    <TableCell className="font-mono">{i === 0 ? b.batchCode : ""}</TableCell>
                    <TableCell className="font-mono text-xs">
                      {i === 0 ? b.importTaskCode : ""}
                    </TableCell>
                    <TableCell className="font-mono">{line.toWarehouseCode}</TableCell>
                    <TableCell className="font-mono">{line.skuCode}</TableCell>
                    <TableCell className="text-right">{line.quantity}</TableCell>
                    <TableCell>
                      {i === 0 && (
                        <Button
                          variant="ghost"
                          size="icon"
                          title="删除该批次（要求删除后各键余量仍覆盖活跃占用）"
                          disabled={pending !== null}
                          onClick={() =>
                            run(`删除批次 ${b.batchCode}`, () =>
                              removeQuotaBatch(code, b.batchCode),
                            )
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
                  <TableCell colSpan={6} className="text-muted-foreground py-4 text-center">
                    暂无额度批次（列表页「导入额度」可添加）
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>

          <h3 className="mt-6 mb-2 font-medium">余量（按 目的仓 × SKU）</h3>
          <p className="text-muted-foreground mb-2 text-xs">
            余量 = Σ批次额度 − Σ活跃占用（调拨单已确认未完成），实时计算
          </p>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>目的仓</TableHead>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">余量</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {(remaining.data ?? []).map((r) => (
                <TableRow key={`${r.toWarehouseCode}-${r.skuCode}`}>
                  <TableCell className="font-mono">{r.toWarehouseCode}</TableCell>
                  <TableCell className="font-mono">{r.skuCode}</TableCell>
                  <TableCell className="text-right font-mono">{r.remaining}</TableCell>
                </TableRow>
              ))}
              {(remaining.data ?? []).length === 0 && (
                <TableRow>
                  <TableCell colSpan={3} className="text-muted-foreground py-4 text-center">
                    暂无余量数据（先导入额度批次）
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </div>
  )
}
