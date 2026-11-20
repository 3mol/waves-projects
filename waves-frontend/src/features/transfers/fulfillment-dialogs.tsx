import { Combobox } from "@/components/form/combobox"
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
import { ApiError } from "@/lib/api/client"
import { addFulfillmentBox, dispatchFulfillment, measureFulfillmentBox } from "@/lib/api/transfer"
import { useLogisticsChannelList } from "@/lib/queries/use-logistics"
import type { FulfillmentResponse } from "@/lib/schemas/transfer"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

/**
 * 履约单操作对话框组：装箱（箱号 + SKU 行项 + 可选按单提示）、称重/量方、交运
 * （勾选箱 + 物流渠道 + 目的地）。对话框各自独立提交，成功后由调用方 invalidate。
 */

type ItemRow = { key: number; skuCode: string; quantity: number }

// ---- 装箱 ----

export function AddBoxDialog({
  open,
  onOpenChange,
  fulfillment,
  onDone,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  fulfillment: FulfillmentResponse
  onDone: () => Promise<void>
}) {
  const [boxCode, setBoxCode] = useState("")
  const [packForOrder, setPackForOrder] = useState("")
  const [items, setItems] = useState<ItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setBoxCode("")
      setPackForOrder("")
      setItems([{ key: 1, skuCode: "", quantity: 1 }])
      setSubmitError(null)
    }
  }, [open])

  const validItems = items.filter((it) => it.skuCode.trim() !== "" && it.quantity >= 1)
  const valid = boxCode.trim() !== "" && validItems.length > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      await addFulfillmentBox(fulfillment.fulfillmentCode, {
        boxCode: boxCode.trim(),
        items: validItems.map((it) => ({ skuCode: it.skuCode.trim(), quantity: it.quantity })),
        packForOrderCode: packForOrder.trim() || undefined,
      })
      toast.success(`箱 ${boxCode.trim()} 已装入`)
      onOpenChange(false)
      await onDone()
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-2xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>装箱</DialogTitle>
          <DialogDescription>
            SKU 须来自成员调拨单（BOX_SKU_NOT_IN_MEMBER_ORDERS 校验）；按单提示为辅助信息非权威
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="boxCode"
              label="箱号"
              required
              value={boxCode}
              onChange={setBoxCode}
              placeholder="BOX-001"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">按单提示（可选）</span>
              <Combobox
                options={fulfillment.memberOrderCodes.map((c) => ({ value: c, label: c }))}
                value={packForOrder}
                onChange={setPackForOrder}
                placeholder="选择调拨单（仅提示）"
                emptyText="无成员调拨单"
              />
            </div>
          </div>
          <div>
            <div className="mb-2 flex items-center justify-between">
              <h4 className="text-sm font-medium">箱内明细</h4>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() =>
                  setItems((its) => [...its, { key: Date.now(), skuCode: "", quantity: 1 }])
                }
              >
                <PlusIcon className="size-4" /> 加一行
              </Button>
            </div>
            <div className="rounded-md border">
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>SKU 编码</TableHead>
                    <TableHead className="w-28">数量</TableHead>
                    <TableHead className="w-10" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {items.map((it) => (
                    <TableRow key={it.key}>
                      <TableCell className="p-1.5">
                        <input
                          className="border-input bg-background h-9 w-full rounded-md border px-3 font-mono text-sm"
                          value={it.skuCode}
                          placeholder="SKU-RED-XL"
                          onChange={(e) =>
                            setItems((its) =>
                              its.map((x) =>
                                x.key === it.key ? { ...x, skuCode: e.target.value } : x,
                              ),
                            )
                          }
                        />
                      </TableCell>
                      <TableCell className="p-1.5">
                        <input
                          type="number"
                          min={1}
                          className="border-input bg-background h-9 w-full rounded-md border px-3 font-mono text-sm"
                          value={it.quantity}
                          onChange={(e) =>
                            setItems((its) =>
                              its.map((x) =>
                                x.key === it.key
                                  ? { ...x, quantity: Number(e.target.value) || 0 }
                                  : x,
                              ),
                            )
                          }
                        />
                      </TableCell>
                      <TableCell className="p-1.5">
                        <Button
                          type="button"
                          variant="ghost"
                          size="icon"
                          disabled={items.length === 1}
                          onClick={() => setItems((its) => its.filter((x) => x.key !== it.key))}
                        >
                          <Trash2Icon className="size-4" />
                        </Button>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          </div>
          {submitError && <p className="text-destructive text-sm">{submitError}</p>}
          <DialogFooter>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "提交中…" : "装箱"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

// ---- 称重 / 量方 ----

export function MeasureBoxDialog({
  open,
  onOpenChange,
  fulfillmentCode,
  boxCode,
  onDone,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  fulfillmentCode: string
  boxCode: string
  onDone: () => Promise<void>
}) {
  const [weight, setWeight] = useState("")
  const [length, setLength] = useState("")
  const [width, setWidth] = useState("")
  const [height, setHeight] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setWeight("")
      setLength("")
      setWidth("")
      setHeight("")
      setSubmitError(null)
    }
  }, [open])

  const num = (v: string) => (v.trim() === "" ? undefined : Number(v))

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSubmitError(null)
    try {
      await measureFulfillmentBox(fulfillmentCode, boxCode, {
        weight: num(weight),
        length: num(length),
        width: num(width),
        height: num(height),
      })
      toast.success(`箱 ${boxCode} 已记录重量/尺寸`)
      onOpenChange(false)
      await onDone()
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>称重 / 量方（{boxCode}）</DialogTitle>
          <DialogDescription>全部可选，填写即覆盖该箱记录</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <Field
              id="weight"
              label="重量（kg）"
              value={weight}
              onChange={setWeight}
              type="number"
              step="0.01"
              min="0"
            />
            <Field
              id="length"
              label="长（cm）"
              value={length}
              onChange={setLength}
              type="number"
              step="0.1"
              min="0"
            />
            <Field
              id="width"
              label="宽（cm）"
              value={width}
              onChange={setWidth}
              type="number"
              step="0.1"
              min="0"
            />
            <Field
              id="height"
              label="高（cm）"
              value={height}
              onChange={setHeight}
              type="number"
              step="0.1"
              min="0"
            />
          </div>
          {submitError && <p className="text-destructive text-sm">{submitError}</p>}
          <DialogFooter>
            <Button type="submit" disabled={submitting}>
              {submitting ? "提交中…" : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

// ---- 交运 ----

export function DispatchDialog({
  open,
  onOpenChange,
  fulfillment,
  onDone,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  fulfillment: FulfillmentResponse
  onDone: () => Promise<void>
}) {
  const { content: channels } = useLogisticsChannelList()
  const [boxCodes, setBoxCodes] = useState<string[]>([])
  const [channelCode, setChannelCode] = useState("")
  const [country, setCountry] = useState("")
  const [zone, setZone] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)
  const [result, setResult] = useState<{ shipmentCode: string; trackingNo: string } | null>(null)

  // biome-ignore lint/correctness/useExhaustiveDependencies: 打开时按最新箱列表初始化勾选，不随 data 引用变化重置用户勾选
  useEffect(() => {
    if (open) {
      // 默认勾选全部未交运的箱
      setBoxCodes(fulfillment.boxes.filter((b) => b.status === "CREATED").map((b) => b.boxCode))
      setChannelCode("")
      setCountry("")
      setZone("")
      setSubmitError(null)
      setResult(null)
    }
  }, [open])

  const dispatchable = fulfillment.boxes.filter((b) => b.status === "CREATED")
  const valid = boxCodes.length > 0 && channelCode !== ""

  function toggleBox(code: string) {
    setBoxCodes((prev) => (prev.includes(code) ? prev.filter((c) => c !== code) : [...prev, code]))
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      const r = await dispatchFulfillment(fulfillment.fulfillmentCode, {
        boxCodes,
        channelCode,
        destinationCountry: country.trim() || undefined,
        destinationZone: zone.trim() || undefined,
      })
      setResult(r)
      toast.success(`已交运：运单 ${r.shipmentCode}`)
      await onDone()
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>交运（创建物流货件）</DialogTitle>
          <DialogDescription>
            勾选本次交运的箱，选择物流渠道；交运后由物流侧多包裹发货，签收事件回写履约
          </DialogDescription>
        </DialogHeader>
        {result ? (
          <div className="space-y-3">
            <p className="text-sm">
              交运成功：运单 <span className="font-mono">{result.shipmentCode}</span>，追踪号{" "}
              <span className="font-mono">{result.trackingNo}</span>
            </p>
            <DialogFooter>
              <Button onClick={() => onOpenChange(false)}>关闭</Button>
            </DialogFooter>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">交运箱 *</span>
              <div className="max-h-44 space-y-1 overflow-y-auto rounded-md border p-2">
                {dispatchable.map((b) => (
                  <label key={b.boxCode} className="flex cursor-pointer items-center gap-2 text-sm">
                    <input
                      type="checkbox"
                      checked={boxCodes.includes(b.boxCode)}
                      onChange={() => toggleBox(b.boxCode)}
                    />
                    <span className="font-mono">{b.boxCode}</span>
                    <span className="text-muted-foreground text-xs">{b.items.length} 种 SKU</span>
                  </label>
                ))}
                {dispatchable.length === 0 && (
                  <p className="text-muted-foreground py-2 text-center text-sm">
                    没有可交运的箱（须先完成装箱）
                  </p>
                )}
              </div>
            </div>
            <div className="space-y-1.5">
              <span className="text-sm font-medium">物流渠道 *</span>
              <Combobox
                options={(channels ?? []).map((c) => ({ value: c.code, label: c.name }))}
                value={channelCode}
                onChange={setChannelCode}
                placeholder="选择渠道"
                emptyText="无渠道（请先在物流中心创建）"
              />
            </div>
            <div className="grid grid-cols-2 gap-4">
              <Field
                id="destCountry"
                label="目的国"
                value={country}
                onChange={setCountry}
                placeholder="CN"
              />
              <Field
                id="destZone"
                label="目的区域"
                value={zone}
                onChange={setZone}
                placeholder="zone-a"
              />
            </div>
            {submitError && <p className="text-destructive text-sm">{submitError}</p>}
            <DialogFooter>
              <Button type="submit" disabled={!valid || submitting}>
                {submitting ? "交运中…" : "交运"}
              </Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  )
}
