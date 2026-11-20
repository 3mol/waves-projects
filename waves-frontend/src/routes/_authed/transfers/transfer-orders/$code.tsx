import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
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

  return (
    <div className="space-y-5">
      {/* 面包屑（B2：muted 链接 + 分隔斜杠 + mono 编码） */}
      <div className="text-muted-foreground flex gap-2 text-[13px]">
        <Link to="/transfers/transfer-orders" className="hover:text-b2-accent hover:underline">
          调拨
        </Link>
        <span>/</span>
        <span>调拨单</span>
        <span>/</span>
        <span className="font-mono">{code}</span>
      </div>

      {/* 单据头：mono 大编码 + 状态胶囊 + 路线 + 操作 */}
      <div className="flex items-center gap-3.5">
        <h1 className="font-mono text-[22px] font-bold tracking-tight">{code}</h1>
        <StatusBadge value={data.status} labelMap={TransferStatusLabels} />
        <span className="text-muted-foreground font-mono text-sm">
          {data.fromWarehouseCode} → {data.toWarehouseCode}
        </span>
        <div className="ml-auto flex gap-2">
          {data.status === "DRAFT" && (
            <Button
              size="sm"
              className="rounded-lg"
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
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => run("作废", () => cancelTransferOrder(code))}
            >
              {pending === "作废" ? "作废中…" : "作废"}
            </Button>
          )}
        </div>
      </div>

      {/* 信息卡网格（B2：8 格、圆角 10、描边、标签 + 等宽值） */}
      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="调拨计划">
          <DocRef type="transfer-plan" code={data.transferPlanCode} />
        </InfoCard>
        <InfoCard label="履约单">
          <DocRef type="transfer-fulfillment" code={data.fulfillmentCode} />
        </InfoCard>
        <InfoCard label="出库单">
          <DocRef type="outbound-order" code={data.outboundOrderCode} />
        </InfoCard>
        <InfoCard label="确认时间">{formatDateTime(data.confirmedAt) || "—"}</InfoCard>
        <InfoCard label="完成时间">{formatDateTime(data.completedAt) || "—"}</InfoCard>
        <InfoCard label="箱数">{data.boxes.length} 箱</InfoCard>
        <InfoCard label="标记">
          {data.labels.length > 0
            ? data.labels.map((l) => ProcessLabelLabels[l] ?? l).join("、")
            : "—"}
        </InfoCard>
        <InfoCard label="备注">{data.remark || "—"}</InfoCard>
      </div>

      {/* 调拨明细（B2：进度条列） */}
      <SectionTitle note={`${data.items.length} 项`}>调拨明细</SectionTitle>
      <div className="overflow-hidden rounded-xl border border-b2-line">
        <Table>
          <TableHeader>
            <TableRow className="bg-b2-paper hover:bg-b2-paper">
              <TableHead className="px-4 py-2.5 text-xs font-semibold">SKU</TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">需求</TableHead>
              <TableHead className="w-[32%] px-4 py-2.5 text-xs font-semibold">
                进度（交运 / 签收）
              </TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">已取消</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {data.items.map((it) => {
              const pct =
                it.quantity > 0 ? Math.round((it.deliveredQuantity / it.quantity) * 100) : 0
              return (
                <TableRow key={it.skuCode}>
                  <TableCell className="px-4 py-3 font-mono">{it.skuCode}</TableCell>
                  <TableCell className="px-4 py-3 text-right font-mono">{it.quantity}</TableCell>
                  <TableCell className="px-4 py-3">
                    <div className="flex items-center gap-2.5">
                      <div className="bg-b2-paper h-1.5 flex-1 overflow-hidden rounded-full border border-b2-line-2">
                        <div
                          className="bg-b2-accent h-full rounded-full transition-[width]"
                          style={{ width: `${pct}%` }}
                        />
                      </div>
                      <span className="text-muted-foreground shrink-0 font-mono text-xs">
                        {it.dispatchedQuantity}/{it.quantity} 交运 · {it.deliveredQuantity} 签收
                      </span>
                    </div>
                  </TableCell>
                  <TableCell className="px-4 py-3 text-right font-mono">
                    {it.cancelledQuantity}
                  </TableCell>
                </TableRow>
              )
            })}
          </TableBody>
        </Table>
      </div>

      {/* 箱列表 */}
      <SectionTitle note={`${data.boxes.length} 箱`}>箱列表</SectionTitle>
      <div className="overflow-hidden rounded-xl border border-b2-line">
        <Table>
          <TableHeader>
            <TableRow className="bg-b2-paper hover:bg-b2-paper">
              <TableHead className="px-4 py-2.5 text-xs font-semibold">箱号</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">状态</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">关联运单</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">入库单</TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">SKU 数</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">交运时间</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">签收时间</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {data.boxes.map((b) => (
              <TableRow key={b.boxCode}>
                <TableCell className="px-4 py-3 font-mono">{b.boxCode}</TableCell>
                <TableCell className="px-4 py-3">
                  <StatusBadge value={b.status} labelMap={BoxStatusLabels} />
                </TableCell>
                <TableCell className="px-4 py-3">
                  <DocRef type="shipment" code={b.shipmentCode} />
                </TableCell>
                <TableCell className="px-4 py-3">
                  <DocRef type="inbound-order" code={b.inboundOrderCode} />
                </TableCell>
                <TableCell className="px-4 py-3 text-right font-mono">{b.items.length}</TableCell>
                <TableCell className="px-4 py-3">{formatDateTime(b.dispatchedAt) || "—"}</TableCell>
                <TableCell className="px-4 py-3">{formatDateTime(b.deliveredAt) || "—"}</TableCell>
              </TableRow>
            ))}
            {data.boxes.length === 0 && (
              <TableRow>
                <TableCell colSpan={7} className="text-muted-foreground p-8 text-center text-sm">
                  暂无箱（确认后由履约单装箱）
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </div>

      {/* 数量流水（B2：时间线） */}
      {flows !== null && (
        <>
          <SectionTitle note="append-only 审计">数量流水</SectionTitle>
          <div className="rounded-xl border border-b2-line px-4 py-1.5">
            {flows.map((f, i) => (
              <div
                key={`${f.sourceRef}-${i}`}
                className="flex items-baseline gap-3.5 border-b border-b2-line-2 py-2.5 last:border-b-0"
              >
                <span
                  className={`mt-1.5 h-2.5 w-2.5 shrink-0 self-center rounded-full ${
                    f.kind === "CANCELLED" ? "bg-b2-line" : "bg-b2-accent"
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

      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/transfers/transfer-orders">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
    </div>
  )
}

/** B2 信息卡：标签 + 等宽值，空值降为 muted。 */
function InfoCard({ label, children }: { label: string; children: React.ReactNode }) {
  const dim = children === "—"
  return (
    <div className="rounded-lg border border-b2-line px-4 py-3">
      <div className="text-muted-foreground mb-0.5 text-xs font-medium">{label}</div>
      <div
        className={`font-mono text-[13.5px] font-medium ${dim ? "text-muted-foreground font-normal" : ""}`}
      >
        {children}
      </div>
    </div>
  )
}

function SectionTitle({ children, note }: { children: React.ReactNode; note?: string }) {
  return (
    <h3 className="mt-6 mb-2 text-[13px] font-bold">
      {children}
      {note ? <span className="text-muted-foreground ml-2 text-xs font-normal">{note}</span> : null}
    </h3>
  )
}

/** 流水来源引用：按前缀识别单据类型（MPS→运单 / OB-→出库 / IB-→入库），其余纯文本。 */
function FlowSourceRef({ sourceRef }: { sourceRef: string }) {
  if (sourceRef.startsWith("MPS")) return <DocRef type="shipment" code={sourceRef} />
  if (sourceRef.startsWith("OB-")) return <DocRef type="outbound-order" code={sourceRef} />
  if (sourceRef.startsWith("IB-")) return <DocRef type="inbound-order" code={sourceRef} />
  return <span>{sourceRef}</span>
}
