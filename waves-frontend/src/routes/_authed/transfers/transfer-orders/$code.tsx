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
import { DocRef } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import { cancelTransferOrder, confirmTransferOrder, listTransferFlows } from "@/lib/api/transfer"
import { useTransferOrder } from "@/lib/queries/use-transfer"
import {
  BoxStatusLabels,
  ProcessLabelLabels,
  TransferFlowKindLabels,
  TransferStatusLabels,
} from "@/lib/schemas/common"
import type { TransferFlowResponse } from "@/lib/schemas/transfer"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/transfers/transfer-orders/$code")({
  component: TransferOrderDetailPage,
})

function TransferOrderDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useTransferOrder(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  // 数量流水（审计/回溯）：确认后才有内容，懒加载一次
  const [flows, setFlows] = useState<TransferFlowResponse[] | null>(null)

  // biome-ignore lint/correctness/useExhaustiveDependencies: 流水仅随状态跃迁刷新一次，依赖整个 data 会在任何字段变化时重查
  useEffect(() => {
    if (!data || data.status === "DRAFT") return
    listTransferFlows(code)
      .then(setFlows)
      .catch(() => setFlows([]))
  }, [data?.status, code])

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await queryClient.invalidateQueries({ queryKey: ["transfer-order"] })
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
            // biome-ignore lint/suspicious/noArrayIndexKey: 骨架屏静态占位行，无稳定 id，索引作 key 安全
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
          <CardTitle>调拨单详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/transfers/transfer-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.transferOrderCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <span className="font-mono">
                {data.fromWarehouseCode} → {data.toWarehouseCode}
              </span>
              <StatusBadge value={data.status} labelMap={TransferStatusLabels} />
            </CardDescription>
          </div>
          <div className="flex gap-2">
            {data.status === "DRAFT" && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("确认", () => confirmTransferOrder(code))}
              >
                {pending === "确认" ? "确认中…" : "确认"}
              </Button>
            )}
            {data.status === "DRAFT" && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("作废", () => cancelTransferOrder(code))}
              >
                {pending === "作废" ? "作废中…" : "作废"}
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          {/* B2 信息卡网格：标签 + 等宽值，空值降为 muted */}
          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            <InfoCard label="路线">
              {data.fromWarehouseCode} → {data.toWarehouseCode}
            </InfoCard>
            <InfoCard label="调拨计划">
              <DocRef type="transfer-plan" code={data.transferPlanCode} />
            </InfoCard>
            <InfoCard label="履约单">
              <DocRef type="transfer-fulfillment" code={data.fulfillmentCode} />
            </InfoCard>
            <InfoCard label="出库单">
              <DocRef type="outbound-order" code={data.outboundOrderCode} />
            </InfoCard>
            <InfoCard label="确认时间">{formatDateTime(data.confirmedAt)}</InfoCard>
            <InfoCard label="完成时间">{formatDateTime(data.completedAt)}</InfoCard>
            <InfoCard label="标记">
              {data.labels.length > 0
                ? data.labels.map((l) => ProcessLabelLabels[l] ?? l).join("、")
                : "—"}
            </InfoCard>
            <InfoCard label="备注">{data.remark || "—"}</InfoCard>
          </div>

          <h3 className="mt-6 mb-2 text-[13px] font-bold">
            调拨明细{" "}
            <span className="text-muted-foreground text-xs font-normal">
              {data.items.length} 项
            </span>
          </h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>SKU</TableHead>
                <TableHead className="text-right">需求</TableHead>
                <TableHead className="w-[30%]">进度（交运 / 签收）</TableHead>
                <TableHead className="text-right">已取消</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.items.map((it) => {
                const pct =
                  it.quantity > 0 ? Math.round((it.deliveredQuantity / it.quantity) * 100) : 0
                return (
                  <TableRow key={it.skuCode}>
                    <TableCell className="font-mono">{it.skuCode}</TableCell>
                    <TableCell className="text-right font-mono">{it.quantity}</TableCell>
                    <TableCell>
                      <div className="flex items-center gap-2.5">
                        <div className="bg-muted h-1.5 flex-1 overflow-hidden rounded-full border">
                          <div
                            className="bg-primary h-full rounded-full transition-[width]"
                            style={{ width: `${pct}%` }}
                          />
                        </div>
                        <span className="text-muted-foreground shrink-0 font-mono text-xs">
                          {it.dispatchedQuantity}/{it.quantity} 交运 · {it.deliveredQuantity} 签收
                        </span>
                      </div>
                    </TableCell>
                    <TableCell className="text-right font-mono">{it.cancelledQuantity}</TableCell>
                  </TableRow>
                )
              })}
            </TableBody>
          </Table>

          <h3 className="mt-6 mb-2 text-[13px] font-bold">
            箱列表{" "}
            <span className="text-muted-foreground text-xs font-normal">
              {data.boxes.length} 箱
            </span>
          </h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>箱号</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>关联运单</TableHead>
                <TableHead className="text-right">SKU 数</TableHead>
                <TableHead>交运时间</TableHead>
                <TableHead>签收时间</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.boxes.map((b) => (
                <TableRow key={b.boxCode}>
                  <TableCell className="font-mono">{b.boxCode}</TableCell>
                  <TableCell>
                    <StatusBadge value={b.status} labelMap={BoxStatusLabels} />
                  </TableCell>
                  <TableCell>
                    <DocRef type="shipment" code={b.shipmentCode} />
                  </TableCell>
                  <TableCell className="text-right">{b.items.length}</TableCell>
                  <TableCell>{formatDateTime(b.dispatchedAt)}</TableCell>
                  <TableCell>{formatDateTime(b.deliveredAt)}</TableCell>
                </TableRow>
              ))}
              {data.boxes.length === 0 && (
                <TableRow>
                  <TableCell colSpan={6} className="text-muted-foreground py-4 text-center">
                    暂无箱
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>

          {flows !== null && (
            <>
              <h3 className="mt-6 mb-1 text-[13px] font-bold">
                数量流水{" "}
                <span className="text-muted-foreground text-xs font-normal">append-only 审计</span>
              </h3>
              <div className="rounded-xl border p-3 px-4">
                {flows.map((f, i) => (
                  <div
                    key={`${f.sourceRef}-${i}`}
                    className="flex items-baseline gap-3.5 border-b py-2.5 last:border-b-0"
                  >
                    <span
                      className={`mt-1.5 h-2.5 w-2.5 shrink-0 self-center rounded-full ${
                        f.kind === "CANCELLED" ? "bg-border" : "bg-primary"
                      }`}
                    />
                    <span className="text-[13.5px] font-bold">
                      {TransferFlowKindLabels[f.kind] ?? f.kind}
                    </span>
                    <span className="font-mono text-xs font-medium text-emerald-600">+{f.qty}</span>
                    <span className="text-muted-foreground font-mono text-xs">
                      {f.skuCode} · <FlowSourceRef sourceRef={f.sourceRef} />
                    </span>
                    <span className="text-muted-foreground ml-auto text-xs">
                      {formatDateTime(f.createdAt)} · {f.operatorId}
                    </span>
                  </div>
                ))}
                {flows.length === 0 && (
                  <p className="text-muted-foreground py-3 text-center text-sm">暂无流水</p>
                )}
              </div>
            </>
          )}
        </CardContent>
      </Card>
    </div>
  )
}

/** B2 信息卡：标签 + 等宽值，空值降为 muted。 */
function InfoCard({ label, children }: { label: string; children: React.ReactNode }) {
  const dim = children === "—"
  return (
    <div className="rounded-lg border px-4 py-3">
      <div className="text-muted-foreground mb-0.5 text-xs font-medium">{label}</div>
      <div
        className={`font-mono text-[13.5px] font-medium ${dim ? "text-muted-foreground font-normal" : ""}`}
      >
        {children}
      </div>
    </div>
  )
}

/** 流水来源引用：按前缀识别单据类型（MPS→运单 / OB-→出库 / IB-→入库），其余纯文本。 */
function FlowSourceRef({ sourceRef }: { sourceRef: string }) {
  if (sourceRef.startsWith("MPS")) return <DocRef type="shipment" code={sourceRef} />
  if (sourceRef.startsWith("OB-")) return <DocRef type="outbound-order" code={sourceRef} />
  if (sourceRef.startsWith("IB-")) return <DocRef type="inbound-order" code={sourceRef} />
  return <span>{sourceRef}</span>
}
