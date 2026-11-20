import { Field } from "@/components/form/field"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Skeleton } from "@/components/ui/skeleton"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import {
  AddBoxDialog,
  DispatchDialog,
  MeasureBoxDialog,
} from "@/features/transfers/fulfillment-dialogs"
import { ApiError } from "@/lib/api/client"
import {
  addFulfillmentMember,
  cancelTransferFulfillment,
  completePacking,
  dispatchToWarehouse,
  listFulfillmentMembers,
  removeFulfillmentBox,
  repackFulfillment,
} from "@/lib/api/transfer"
import { useTransferFulfillment } from "@/lib/queries/use-transfer"
import { BoxStatusLabels, TransferFulfillmentStatusLabels } from "@/lib/schemas/common"
import type { FulfillmentMemberResponse } from "@/lib/schemas/transfer"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ArrowLeft, PackageIcon, RulerIcon, SendIcon, Trash2Icon, UserPlusIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/transfers/fulfillments/$code")({
  component: FulfillmentDetailPage,
})

function FulfillmentDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useTransferFulfillment(code)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [members, setMembers] = useState<FulfillmentMemberResponse[] | null>(null)
  // 对话框
  const [addBoxOpen, setAddBoxOpen] = useState(false)
  const [measureBox, setMeasureBox] = useState<string | null>(null)
  const [dispatchOpen, setDispatchOpen] = useState(false)
  const [addMemberOpen, setAddMemberOpen] = useState(false)
  const [newMemberCode, setNewMemberCode] = useState("")

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: ["transfer-fulfillment"] })
    await queryClient.invalidateQueries({ queryKey: ["transfer-order"] })
  }

  async function run(action: string, fn: () => Promise<unknown>) {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await refresh()
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  // 成员对账视图随详情加载（一次）
  // biome-ignore lint/correctness/useExhaustiveDependencies: 成员列表仅随单据切换加载一次，无需随 data 引用变化重查
  useEffect(() => {
    if (!data) return
    listFulfillmentMembers(code)
      .then(setMembers)
      .catch(() => setMembers(null))
  }, [code, data?.fulfillmentCode])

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
          <CardTitle>调拨履约详情</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-destructive text-sm">加载失败：{error?.message ?? "未知错误"}</p>
        </CardContent>
      </Card>
    )
  }

  const status = data.status
  const canDispatchToWarehouse = status === "PENDING"
  const canPack = status === "WAREHOUSE_PROCESSING"
  const canRepack = status === "WAIT_TRANSPORT"
  const canDispatch = status === "WAIT_TRANSPORT" && data.boxes.some((b) => b.status === "CREATED")
  const canAddMember = status === "PENDING"
  const canCancel =
    status === "PENDING" || status === "WAREHOUSE_PROCESSING" || status === "WAIT_TRANSPORT"

  return (
    <div className="flex flex-col gap-4">
      <Button asChild variant="ghost" size="sm" className="w-fit">
        <Link to="/transfers/fulfillments">
          <ArrowLeft className="size-4" />
          返回列表
        </Link>
      </Button>
      <Card>
        <CardHeader className="flex-row items-start justify-between space-y-0">
          <div className="space-y-1">
            <CardTitle>{data.fulfillmentCode}</CardTitle>
            <CardDescription className="flex items-center gap-3">
              <StatusBadge value={data.status} labelMap={TransferFulfillmentStatusLabels} />
              <span className="font-mono">目的仓 {data.toWarehouseCode}</span>
              <span>{data.boxes.length} 箱</span>
            </CardDescription>
          </div>
          <div className="flex flex-wrap justify-end gap-2">
            {canDispatchToWarehouse && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("下发仓库", () => dispatchToWarehouse(code))}
              >
                {pending === "下发仓库" ? "下发中…" : "下发仓库"}
              </Button>
            )}
            {canPack && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => setAddBoxOpen(true)}
              >
                <PackageIcon className="size-4" /> 装箱
              </Button>
            )}
            {canPack && data.boxes.length > 0 && (
              <Button
                size="sm"
                disabled={pending !== null}
                onClick={() => run("装箱完成", () => completePacking(code))}
              >
                {pending === "装箱完成" ? "提交中…" : "装箱完成"}
              </Button>
            )}
            {canRepack && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("重装箱", () => repackFulfillment(code))}
              >
                重装箱
              </Button>
            )}
            {canDispatch && (
              <Button size="sm" disabled={pending !== null} onClick={() => setDispatchOpen(true)}>
                <SendIcon className="size-4" /> 交运
              </Button>
            )}
            {canAddMember && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => {
                  setNewMemberCode("")
                  setAddMemberOpen(true)
                }}
              >
                <UserPlusIcon className="size-4" /> 追加成员
              </Button>
            )}
            {canCancel && (
              <Button
                size="sm"
                variant="outline"
                disabled={pending !== null}
                onClick={() => run("取消", () => cancelTransferFulfillment(code))}
              >
                {pending === "取消" ? "取消中…" : "取消"}
              </Button>
            )}
          </div>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[140px_1fr] gap-y-3 text-sm">
            <dt className="text-muted-foreground">成员调拨单</dt>
            <dd className="font-mono">{data.memberOrderCodes.join("、") || "—"}</dd>
            <dt className="text-muted-foreground">物流渠道</dt>
            <dd className="font-mono">{data.channelCode || "—"}</dd>
            {data.remark && (
              <>
                <dt className="text-muted-foreground">备注</dt>
                <dd>{data.remark}</dd>
              </>
            )}
          </dl>

          {members !== null && members.length > 0 && (
            <>
              <h3 className="mt-6 mb-2 font-medium">成员对账</h3>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>调拨单</TableHead>
                    <TableHead>调拨单状态</TableHead>
                    <TableHead>加入履约</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {members.map((m) => (
                    <TableRow key={m.transferOrderCode}>
                      <TableCell className="font-mono">{m.transferOrderCode}</TableCell>
                      <TableCell>{m.status ?? "—"}</TableCell>
                      <TableCell>{m.joined ? "是" : "否"}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </>
          )}

          <h3 className="mt-6 mb-2 font-medium">箱列表（{data.boxes.length}）</h3>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>箱号</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>明细</TableHead>
                <TableHead className="text-right">重量(kg)</TableHead>
                <TableHead>关联运单</TableHead>
                <TableHead>入库单</TableHead>
                <TableHead>交运时间</TableHead>
                <TableHead className="w-20" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {data.boxes.map((b) => (
                <TableRow key={b.boxCode}>
                  <TableCell className="font-mono">{b.boxCode}</TableCell>
                  <TableCell>
                    <StatusBadge value={b.status} labelMap={BoxStatusLabels} />
                  </TableCell>
                  <TableCell className="text-xs">
                    {b.items.map((it) => `${it.skuCode}×${it.quantity}`).join("、") || "—"}
                  </TableCell>
                  <TableCell className="text-right font-mono">{b.weight ?? "—"}</TableCell>
                  <TableCell className="font-mono text-xs">{b.shipmentCode || "—"}</TableCell>
                  <TableCell className="font-mono text-xs">{b.inboundOrderCode || "—"}</TableCell>
                  <TableCell>{formatDateTime(b.dispatchedAt)}</TableCell>
                  <TableCell>
                    <div className="flex gap-1">
                      {b.status === "CREATED" && (
                        <>
                          <Button
                            variant="ghost"
                            size="icon"
                            title="称重/量方"
                            onClick={() => setMeasureBox(b.boxCode)}
                          >
                            <RulerIcon className="size-4" />
                          </Button>
                          <Button
                            variant="ghost"
                            size="icon"
                            title="拆箱"
                            disabled={pending !== null}
                            onClick={() =>
                              run(`拆箱 ${b.boxCode}`, () => removeFulfillmentBox(code, b.boxCode))
                            }
                          >
                            <Trash2Icon className="size-4" />
                          </Button>
                        </>
                      )}
                    </div>
                  </TableCell>
                </TableRow>
              ))}
              {data.boxes.length === 0 && (
                <TableRow>
                  <TableCell colSpan={8} className="text-muted-foreground py-4 text-center">
                    暂无箱（仓库处理中可「装箱」）
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>

          {data.inboundLinks.length > 0 && (
            <>
              <h3 className="mt-6 mb-2 font-medium">入库关联（{data.inboundLinks.length}）</h3>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>运单</TableHead>
                    <TableHead>入库单</TableHead>
                    <TableHead>已确认</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {data.inboundLinks.map((l) => (
                    <TableRow key={`${l.shipmentCode}-${l.inboundOrderCode}`}>
                      <TableCell className="font-mono">{l.shipmentCode}</TableCell>
                      <TableCell className="font-mono">{l.inboundOrderCode}</TableCell>
                      <TableCell>{l.confirmed ? "是" : "否"}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </>
          )}

          {data.allocations.length > 0 && (
            <>
              <h3 className="mt-6 mb-2 font-medium">货件分配（{data.allocations.length}）</h3>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>运单</TableHead>
                    <TableHead>调拨单</TableHead>
                    <TableHead>SKU</TableHead>
                    <TableHead className="text-right">数量</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {data.allocations.map((a, i) => (
                    <TableRow key={`${a.shipmentCode}-${a.transferOrderCode}-${a.skuCode}-${i}`}>
                      <TableCell className="font-mono">{a.shipmentCode}</TableCell>
                      <TableCell className="font-mono">{a.transferOrderCode}</TableCell>
                      <TableCell className="font-mono">{a.skuCode}</TableCell>
                      <TableCell className="text-right font-mono">{a.quantity}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </>
          )}
        </CardContent>
      </Card>

      {addBoxOpen && (
        <AddBoxDialog
          open={addBoxOpen}
          onOpenChange={setAddBoxOpen}
          fulfillment={data}
          onDone={refresh}
        />
      )}
      {measureBox !== null && (
        <MeasureBoxDialog
          open={measureBox !== null}
          onOpenChange={(o) => !o && setMeasureBox(null)}
          fulfillmentCode={code}
          boxCode={measureBox}
          onDone={refresh}
        />
      )}
      {dispatchOpen && (
        <DispatchDialog
          open={dispatchOpen}
          onOpenChange={setDispatchOpen}
          fulfillment={data}
          onDone={refresh}
        />
      )}

      {/* 追加成员（PENDING 态，交运前） */}
      {addMemberOpen && (
        <Dialog open={addMemberOpen} onOpenChange={setAddMemberOpen}>
          <DialogContent className="max-w-md">
            <DialogHeader>
              <DialogTitle>追加成员调拨单</DialogTitle>
              <DialogDescription>仅限同目的仓、已确认且未加入其他履约的调拨单</DialogDescription>
            </DialogHeader>
            <Field
              id="newMemberCode"
              label="调拨单编码"
              required
              value={newMemberCode}
              onChange={setNewMemberCode}
              placeholder="TO-2026-001"
            />
            <div className="flex justify-end gap-2">
              <Button variant="outline" size="sm" onClick={() => setAddMemberOpen(false)}>
                取消
              </Button>
              <Button
                size="sm"
                disabled={newMemberCode.trim() === "" || pending !== null}
                onClick={() =>
                  run("追加成员", async () => {
                    await addFulfillmentMember(code, newMemberCode.trim())
                    setAddMemberOpen(false)
                  })
                }
              >
                {pending === "追加成员" ? "追加中…" : "追加"}
              </Button>
            </div>
          </DialogContent>
        </Dialog>
      )}
    </div>
  )
}
