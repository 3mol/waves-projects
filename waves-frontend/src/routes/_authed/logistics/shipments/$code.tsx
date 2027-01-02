import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { Badge } from "@/components/ui/badge"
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
import {
  addShipmentEvent,
  completeShipment,
  markShipmentDelivered,
  markShipmentException,
  pickupShipment,
  printShipmentLabel,
} from "@/lib/api/logistics"
import { useShipment } from "@/lib/queries/use-logistics"
import { ShipmentStatusLabels, ShipmentStatusSchema } from "@/lib/schemas/common"
import type { ShipmentEvent } from "@/lib/schemas/logistics"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/logistics/shipments/$code")({
  component: ShipmentDetailPage,
})

function ShipmentDetailPage() {
  const { code } = Route.useParams()
  const { data, isLoading, error } = useShipment(code)
  const queryClient = useQueryClient()

  const [pending, setPending] = useState<string | null>(null)
  const [excOpen, setExcOpen] = useState(false)
  const [excDesc, setExcDesc] = useState("")
  const [eventOpen, setEventOpen] = useState(false)
  const [eventForm, setEventForm] = useState({
    location: "",
    description: "",
    statusCode: "",
  })

  const statusOptions: ComboboxOption[] = useMemo(
    () => [
      { value: "", label: "不变更运单状态" },
      ...ShipmentStatusSchema.options
        .filter((s) => s !== "COMPLETED" && s !== "EXCEPTION")
        .map((s) => ({
          value: s,
          label: `${ShipmentStatusLabels[s] ?? s} (${s})`,
        })),
    ],
    [],
  )

  async function run(action: string, fn: () => Promise<unknown>): Promise<boolean> {
    setPending(action)
    try {
      await fn()
      toast.success(`已${action}`)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["shipment"] }),
        queryClient.invalidateQueries({ queryKey: ["package"] }),
        queryClient.invalidateQueries({ queryKey: ["fulfillment-order"] }),
        queryClient.invalidateQueries({ queryKey: ["settlement-item"] }),
      ])
      return true
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
      return false
    } finally {
      setPending(null)
    }
  }

  async function submitException() {
    if (!excDesc.trim()) {
      toast.error("请输入异常描述")
      return
    }
    const ok = await run("标记异常", () => markShipmentException(code, excDesc.trim()))
    if (ok) {
      setExcOpen(false)
      setExcDesc("")
    }
  }

  async function submitEvent() {
    if (!eventForm.description.trim()) {
      toast.error("请输入轨迹描述")
      return
    }
    const ok = await run("上报轨迹", () =>
      addShipmentEvent(code, {
        location: eventForm.location.trim(),
        description: eventForm.description.trim(),
        statusCode: eventForm.statusCode || undefined,
      }),
    )
    if (ok) {
      setEventOpen(false)
      setEventForm({ location: "", description: "", statusCode: "" })
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={8} />
  if (error || !data) return <B2ErrorCard message={(error as Error | null)?.message} />

  const timeline = [...data.events].sort(
    (a, b) => new Date(b.eventTime).getTime() - new Date(a.eventTime).getTime(),
  )
  const canUpdate = data.status !== "COMPLETED" && data.status !== "EXCEPTION"

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/logistics/shipments" domainLabel="运单" code={code} />

      <B2DetailHeader
        code={data.shipmentCode}
        badge={<B2Badge status={data.status} labels={ShipmentStatusLabels} />}
        subtitle={`跟踪号：${data.trackingNo || "—"}`}
        actions={
          <>
            {data.status === "CREATED" && (
              <ActionButton
                label="打印面单"
                pending={pending === "打印面单"}
                disabled={pending !== null}
                onClick={() => run("打印面单", () => printShipmentLabel(code))}
              />
            )}
            {data.status === "LABEL_PRINTED" && (
              <ActionButton
                label="揽收"
                pending={pending === "揽收"}
                disabled={pending !== null}
                onClick={() => run("揽收", () => pickupShipment(code))}
              />
            )}
            {canUpdate && (
              <>
                <Button
                  size="sm"
                  variant="outline"
                  className="rounded-lg"
                  disabled={pending !== null}
                  onClick={() => setEventOpen(true)}
                >
                  上报轨迹
                </Button>
                {data.status !== "DELIVERED" && (
                  <ActionButton
                    label="标记签收"
                    variant="outline"
                    pending={pending === "标记签收"}
                    disabled={pending !== null}
                    onClick={() => run("标记签收", () => markShipmentDelivered(code))}
                  />
                )}
                {data.status === "DELIVERED" && (
                  <ActionButton
                    label="完成"
                    pending={pending === "完成"}
                    disabled={pending !== null}
                    onClick={() => run("完成", () => completeShipment(code))}
                  />
                )}
                <Button
                  size="sm"
                  variant="destructive"
                  className="rounded-lg"
                  disabled={pending !== null}
                  onClick={() => setExcOpen(true)}
                >
                  标记异常
                </Button>
              </>
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="包裹号">
          <DocRef type="package" code={data.packageCode} />
        </InfoCard>
        <InfoCard label="物流渠道">{data.channelCode}</InfoCard>
        <InfoCard label="目的国">{data.destinationCountry || "—"}</InfoCard>
        <InfoCard label="目的区域">{data.destinationZone || "—"}</InfoCard>
        <InfoCard label="重量">
          {data.weight != null ? `${Number(data.weight).toFixed(2)} kg` : "—"}
        </InfoCard>
        <InfoCard label="运费">
          {data.freight != null && data.currencyCode && data.currencyCode !== "CNY"
            ? `${data.currencyCode} `
            : ""}
          {formatMoney(data.freight)}
        </InfoCard>
        <InfoCard label="物流属性">
          {data.logisticsAttributes.length === 0 ? (
            "—"
          ) : (
            <div className="flex flex-wrap gap-1 pt-0.5 font-sans">
              {data.logisticsAttributes.map((a) => (
                <Badge key={a} variant="outline" className="text-xs">
                  {a}
                </Badge>
              ))}
            </div>
          )}
        </InfoCard>
        <InfoCard label="状态">
          <B2Badge status={data.status} labels={ShipmentStatusLabels} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${timeline.length} 条`}>物流轨迹</SectionTitle>
      <B2Table<ShipmentEvent>
        columns={[
          {
            key: "eventTime",
            header: "时间",
            cell: (ev) => (
              <span className="whitespace-nowrap font-mono text-xs">
                {formatDateTime(ev.eventTime)}
              </span>
            ),
          },
          {
            key: "location",
            header: "地点",
            cell: (ev) => ev.location || "—",
          },
          {
            key: "description",
            header: "事件描述",
            cell: (ev) => ev.description,
          },
          {
            key: "statusCode",
            header: "状态节点",
            cell: (ev) =>
              ev.statusCode ? (
                <B2Badge status={ev.statusCode} labels={ShipmentStatusLabels} />
              ) : (
                "—"
              ),
          },
        ]}
        data={timeline}
        rowKey={(ev) => `${ev.id}-${ev.eventTime}-${ev.description}`}
        emptyText="暂无物流轨迹"
      />

      <Dialog open={eventOpen} onOpenChange={(o) => pending === null && setEventOpen(o)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>上报物流轨迹</DialogTitle>
            <DialogDescription>记录运单 {data.shipmentCode} 的最新路由事件</DialogDescription>
          </DialogHeader>
          <div className="space-y-3">
            <Field
              id="ev-location"
              label="节点地点"
              value={eventForm.location}
              onChange={(v) => setEventForm((p) => ({ ...p, location: v }))}
              placeholder="如：深圳转运中心 / Los Angeles"
            />
            <Field
              id="ev-desc"
              label="事件描述"
              required
              value={eventForm.description}
              onChange={(v) => setEventForm((p) => ({ ...p, description: v }))}
              placeholder="如：已离开分拣中心 / 清关完成"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">同步推进运单状态（可选）</span>
              <Combobox
                options={statusOptions}
                value={eventForm.statusCode}
                onChange={(v) => setEventForm((p) => ({ ...p, statusCode: v }))}
                placeholder="选择目标状态（可选）"
              />
            </div>
          </div>
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setEventOpen(false)}
              disabled={pending !== null}
            >
              取消
            </Button>
            <Button onClick={submitEvent} disabled={pending !== null}>
              {pending === "上报轨迹" ? "提交中…" : "确认上报"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={excOpen} onOpenChange={(o) => pending === null && setExcOpen(o)}>
        <DialogContent className="max-w-md">
          <DialogHeader>
            <DialogTitle>确认标记运单 {data.shipmentCode} 为异常？</DialogTitle>
            <DialogDescription>
              标记异常后将记录异常轨迹事件，运单进入 EXCEPTION 终态。
            </DialogDescription>
          </DialogHeader>
          <Input
            placeholder="请输入异常情况描述（必填）"
            value={excDesc}
            onChange={(e) => setExcDesc(e.target.value)}
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setExcOpen(false)} disabled={pending !== null}>
              返回
            </Button>
            <Button variant="destructive" onClick={submitException} disabled={pending !== null}>
              {pending === "标记异常" ? "提交中…" : "确认标记异常"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
