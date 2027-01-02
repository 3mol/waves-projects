import { Combobox, type ComboboxOption } from "@/components/form/combobox"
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
import { Input } from "@/components/ui/input"
import {
  ActionButton,
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
  B2Table,
  InfoCard,
  SectionTitle,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { ApiError } from "@/lib/api/client"
import { handoverPackage, packPackage, weighPackage } from "@/lib/api/order"
import { useLogisticsChannelOptions } from "@/lib/queries/use-logistics"
import { usePackage } from "@/lib/queries/use-order"
import { PackageStatusLabels } from "@/lib/schemas/common"
import type { PackageResponse } from "@/lib/schemas/order"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/orders/packages/$code")({
  component: PackageDetailPage,
})

function PackageDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = usePackage(code)
  const [handoverOpen, setHandoverOpen] = useState(false)
  const { data: channels } = useLogisticsChannelOptions(handoverOpen)
  const queryClient = useQueryClient()

  const [pending, setPending] = useState<string | null>(null)
  const [weighOpen, setWeighOpen] = useState(false)
  const [weight, setWeight] = useState("")
  const [handover, setHandover] = useState({
    channelCode: "",
    destinationCountry: "",
    destinationZone: "",
  })

  const channelOptions: ComboboxOption[] = useMemo(
    () =>
      (channels ?? [])
        .filter((c) => c.enabled)
        .map((c) => ({ value: c.code, label: `${c.name}（${c.carrier}）` })),
    [channels],
  )

  async function run(action: string, fn: () => Promise<unknown>): Promise<boolean> {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["package"] }),
        queryClient.invalidateQueries({ queryKey: ["fulfillment-order"] }),
        queryClient.invalidateQueries({ queryKey: ["sales-order"] }),
        queryClient.invalidateQueries({ queryKey: ["outbound-order"] }),
        queryClient.invalidateQueries({ queryKey: ["inventory"] }),
        queryClient.invalidateQueries({ queryKey: ["shipment"] }),
      ])
      return true
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
      return false
    } finally {
      setPending(null)
    }
  }

  function openWeighDialog() {
    setWeight(data?.weight != null ? String(data.weight) : "")
    setWeighOpen(true)
  }

  async function submitWeigh() {
    const w = Number(weight)
    if (!Number.isFinite(w) || w <= 0) {
      toast.error("请输入有效重量")
      return
    }
    const ok = await run("称重", () => weighPackage(code, w))
    if (ok) {
      setWeighOpen(false)
      setWeight("")
    }
  }

  async function submitHandover() {
    const channelCode = handover.channelCode.trim()
    const destinationCountry = handover.destinationCountry.trim()
    const destinationZone = handover.destinationZone.trim()
    if (!channelCode || !destinationCountry || !destinationZone) {
      toast.error("请填写完整交接信息")
      return
    }
    const ok = await run("交接", () =>
      handoverPackage(code, { channelCode, destinationCountry, destinationZone }),
    )
    if (ok) {
      setHandoverOpen(false)
      setHandover({ channelCode: "", destinationCountry: "", destinationZone: "" })
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={4} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/orders/packages" domainLabel="包裹" code={code} />

      <B2DetailHeader
        code={data.packageCode}
        badge={<B2Badge status={data.status} labels={PackageStatusLabels} />}
        actions={
          <>
            {data.status === "CREATED" && (
              <>
                <Button
                  size="sm"
                  variant="outline"
                  className="rounded-lg"
                  disabled={pending !== null}
                  onClick={openWeighDialog}
                >
                  称重
                </Button>
                <ActionButton
                  label="打包"
                  pending={pending === "打包"}
                  disabled={pending !== null}
                  onClick={() => run("打包", () => packPackage(code))}
                />
              </>
            )}
            {data.status === "PACKED" && (
              <Button
                size="sm"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setHandoverOpen(true)}
              >
                交接
              </Button>
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="履约单号">
          <DocRef type="fulfillment-order" code={data.fulfillmentOrderCode} />
        </InfoCard>
        <InfoCard label="运单号">
          <DocRef type="shipment" code={data.shipmentCode} />
        </InfoCard>
        <InfoCard label="重量">
          {data.weight != null ? `${Number(data.weight).toFixed(2)} kg` : "—"}
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
        <InfoCard label="明细数">{data.items.length} 项</InfoCard>
      </div>

      <SectionTitle note={`${data.items.length} 项`}>包裹明细</SectionTitle>
      <B2Table<PackageResponse["items"][number]>
        columns={[
          {
            key: "skuCode",
            header: "SKU",
            cell: (it) => <DocRef type="sku" code={it.skuCode} />,
          },
          {
            key: "quantity",
            header: "数量",
            className: "text-right",
            cell: (it) => <span className="font-mono">{it.quantity}</span>,
          },
        ]}
        data={data.items}
        rowKey={(it) => it.skuCode}
        emptyText="暂无明细"
      />

      <Dialog open={weighOpen} onOpenChange={setWeighOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>包裹称重</DialogTitle>
            <DialogDescription>输入实际重量（kg）</DialogDescription>
          </DialogHeader>
          <Input
            type="number"
            min={0.01}
            step="0.01"
            placeholder="重量（kg）"
            value={weight}
            onChange={(e) => setWeight(e.target.value)}
          />
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setWeighOpen(false)}
              disabled={pending !== null}
            >
              取消
            </Button>
            <Button onClick={submitWeigh} disabled={pending !== null}>
              {pending === "称重" ? "提交中…" : "确认"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={handoverOpen} onOpenChange={setHandoverOpen}>
        <DialogContent className="max-w-lg">
          <DialogHeader>
            <DialogTitle>物流交接</DialogTitle>
            <DialogDescription>
              选择已启用物流渠道与目的地信息，确认后自动生成运单
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">物流渠道 *</span>
              <Combobox
                options={channelOptions}
                value={handover.channelCode}
                onChange={(v) => setHandover((p) => ({ ...p, channelCode: v }))}
                placeholder="选择渠道"
                emptyText="暂无已启用物流渠道（请先在「物流渠道」创建或启用）"
              />
            </div>
            <Field
              id="destinationCountry"
              label="目的国"
              required
              value={handover.destinationCountry}
              onChange={(v) => setHandover((p) => ({ ...p, destinationCountry: v }))}
            />
            <Field
              id="destinationZone"
              label="目的区域"
              required
              value={handover.destinationZone}
              onChange={(v) => setHandover((p) => ({ ...p, destinationZone: v }))}
            />
          </div>
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setHandoverOpen(false)}
              disabled={pending !== null}
            >
              取消
            </Button>
            <Button onClick={submitHandover} disabled={pending !== null}>
              {pending === "交接" ? "提交中…" : "确认交接"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
