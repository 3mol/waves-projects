import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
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
import { B2Badge, ConfirmActionButton, InfoCard, SectionTitle } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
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
  const canDispatchToWarehouse = status === "PENDING"
  const canPack = status === "WAREHOUSE_PROCESSING"
  const canRepack = status === "WAIT_TRANSPORT"
  const canDispatch = status === "WAIT_TRANSPORT" && data.boxes.some((b) => b.status === "CREATED")
  const canAddMember = status === "PENDING"
  const canCancel =
    status === "PENDING" || status === "WAREHOUSE_PROCESSING" || status === "WAIT_TRANSPORT"

  return (
    <div className="space-y-5">
      {/* 面包屑即返回入口 */}
      <div className="text-muted-foreground flex items-center gap-2 text-[13px]">
        <ArrowLeft className="size-3.5" />
        <Link to="/transfers/fulfillments" className="hover:text-b2-accent hover:underline">
          返回列表
        </Link>
        <span>/</span>
        <span>调拨履约</span>
        <span>/</span>
        <span className="font-mono">{code}</span>
      </div>

      {/* 单据头 */}
      <div className="flex items-center gap-3.5">
        <h1 className="font-mono text-[22px] font-bold tracking-tight">{code}</h1>
        <B2Badge status={status} labels={TransferFulfillmentStatusLabels} />
        <span className="text-muted-foreground font-mono text-sm">
          目的仓 {data.toWarehouseCode}
        </span>
        <div className="ml-auto flex flex-wrap justify-end gap-2">
          {canDispatchToWarehouse && (
            <Button
              size="sm"
              className="rounded-lg"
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
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => setAddBoxOpen(true)}
            >
              <PackageIcon className="size-4" /> 装箱
            </Button>
          )}
          {canPack && data.boxes.length > 0 && (
            <Button
              size="sm"
              className="rounded-lg"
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
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => run("重装箱", () => repackFulfillment(code))}
            >
              重装箱
            </Button>
          )}
          {canDispatch && (
            <Button
              size="sm"
              className="rounded-lg"
              disabled={pending !== null}
              onClick={() => setDispatchOpen(true)}
            >
              <SendIcon className="size-4" /> 交运
            </Button>
          )}
          {canAddMember && (
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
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
            <ConfirmActionButton
              label="取消"
              pending={pending === "取消"}
              disabled={pending !== null}
              confirmTitle={`确认取消调拨履约单 ${code}？`}
              confirmDescription="取消后该调拨履约单将不可恢复。"
              onConfirm={() => run("取消", () => cancelTransferFulfillment(code))}
            />
          )}
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="状态">
          <B2Badge status={status} labels={TransferFulfillmentStatusLabels} />
        </InfoCard>
        <InfoCard label="目的仓">{data.toWarehouseCode}</InfoCard>
        <InfoCard label="物流渠道">{data.channelCode || "—"}</InfoCard>
        <InfoCard label="箱数">{data.boxes.length} 箱</InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      {/* 成员对账 */}
      {members !== null && members.length > 0 && (
        <>
          <SectionTitle note={`${members.filter((m) => m.joined).length} 张已加入`}>
            成员调拨单
          </SectionTitle>
          <div className="overflow-hidden rounded-xl border border-b2-line">
            <Table>
              <TableHeader>
                <TableRow className="bg-b2-paper hover:bg-b2-paper">
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">调拨单</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">调拨单状态</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">加入履约</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {members.map((m) => (
                  <TableRow key={m.transferOrderCode}>
                    <TableCell className="px-4 py-3">
                      <DocRef type="transfer-order" code={m.transferOrderCode} />
                    </TableCell>
                    <TableCell className="px-4 py-3">{m.status ?? "—"}</TableCell>
                    <TableCell className="px-4 py-3">
                      {m.joined ? "是" : <span className="text-muted-foreground">否</span>}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        </>
      )}

      {/* 箱列表 */}
      <SectionTitle note={`${data.boxes.length} 箱`}>箱列表</SectionTitle>
      <div className="overflow-hidden rounded-xl border border-b2-line">
        <Table>
          <TableHeader>
            <TableRow className="bg-b2-paper hover:bg-b2-paper">
              <TableHead className="px-4 py-2.5 text-xs font-semibold">箱号</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">状态</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">明细</TableHead>
              <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">
                重量(kg)
              </TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">关联运单</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">入库单</TableHead>
              <TableHead className="px-4 py-2.5 text-xs font-semibold">交运时间</TableHead>
              <TableHead className="w-20 px-4 py-2.5" />
            </TableRow>
          </TableHeader>
          <TableBody>
            {data.boxes.map((b) => (
              <TableRow key={b.boxCode}>
                <TableCell className="px-4 py-3 font-mono text-xs">{b.boxCode}</TableCell>
                <TableCell className="px-4 py-3">
                  <B2Badge status={b.status} labels={BoxStatusLabels} />
                </TableCell>
                <TableCell className="text-muted-foreground px-4 py-3 text-xs">
                  {b.items.map((it) => `${it.skuCode}×${it.quantity}`).join("、") || "—"}
                </TableCell>
                <TableCell className="px-4 py-3 text-right font-mono">{b.weight ?? "—"}</TableCell>
                <TableCell className="px-4 py-3">
                  <DocRef type="multi-package-shipment" code={b.shipmentCode} />
                </TableCell>
                <TableCell className="px-4 py-3">
                  <DocRef type="inbound-order" code={b.inboundOrderCode} />
                </TableCell>
                <TableCell className="px-4 py-3">{formatDateTime(b.dispatchedAt) || "—"}</TableCell>
                <TableCell className="px-4 py-3">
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
                <TableCell colSpan={8} className="text-muted-foreground p-8 text-center text-sm">
                  暂无箱（仓库处理中可「装箱」）
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </div>

      {/* 入库关联 */}
      {data.inboundLinks.length > 0 && (
        <>
          <SectionTitle note={`${data.inboundLinks.length} 条`}>入库关联</SectionTitle>
          <div className="overflow-hidden rounded-xl border border-b2-line">
            <Table>
              <TableHeader>
                <TableRow className="bg-b2-paper hover:bg-b2-paper">
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">运单</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">入库单</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">已确认</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.inboundLinks.map((l) => (
                  <TableRow key={`${l.shipmentCode}-${l.inboundOrderCode}`}>
                    <TableCell className="px-4 py-3">
                      <DocRef type="multi-package-shipment" code={l.shipmentCode} />
                    </TableCell>
                    <TableCell className="px-4 py-3">
                      <DocRef type="inbound-order" code={l.inboundOrderCode} />
                    </TableCell>
                    <TableCell className="px-4 py-3">
                      {l.confirmed ? "是" : <span className="text-muted-foreground">否</span>}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        </>
      )}

      {/* 货件分配 */}
      {data.allocations.length > 0 && (
        <>
          <SectionTitle note={`${data.allocations.length} 条`}>货件分配</SectionTitle>
          <div className="overflow-hidden rounded-xl border border-b2-line">
            <Table>
              <TableHeader>
                <TableRow className="bg-b2-paper hover:bg-b2-paper">
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">运单</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">调拨单</TableHead>
                  <TableHead className="px-4 py-2.5 text-xs font-semibold">SKU</TableHead>
                  <TableHead className="px-4 py-2.5 text-right text-xs font-semibold">
                    数量
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.allocations.map((a, i) => (
                  <TableRow key={`${a.shipmentCode}-${a.transferOrderCode}-${a.skuCode}-${i}`}>
                    <TableCell className="px-4 py-3">
                      <DocRef type="multi-package-shipment" code={a.shipmentCode} />
                    </TableCell>
                    <TableCell className="px-4 py-3">
                      <DocRef type="transfer-order" code={a.transferOrderCode} />
                    </TableCell>
                    <TableCell className="px-4 py-3 font-mono text-xs">{a.skuCode}</TableCell>
                    <TableCell className="px-4 py-3 text-right font-mono">{a.quantity}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        </>
      )}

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
          <DialogFooter>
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
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
