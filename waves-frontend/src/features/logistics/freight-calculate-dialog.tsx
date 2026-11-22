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
import { ApiError } from "@/lib/api/client"
import { calculateFreight } from "@/lib/api/logistics"
import { useLogisticsChannelOptions } from "@/lib/queries/use-logistics"
import type { FreightResponse } from "@/lib/schemas/logistics"
import { formatMoney } from "@/lib/utils"
import { useEffect, useMemo, useState } from "react"

export function FreightCalculateDialog({
  open,
  onOpenChange,
  defaultChannelCode = "",
  defaultDestinationZone = "",
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  defaultChannelCode?: string
  defaultDestinationZone?: string
}) {
  const { data: channels } = useLogisticsChannelOptions(open)
  const [channelCode, setChannelCode] = useState("")
  const [destinationZone, setDestinationZone] = useState("")
  const [weight, setWeight] = useState("1.5")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<FreightResponse | null>(null)

  useEffect(() => {
    if (!open) return
    setChannelCode(defaultChannelCode)
    setDestinationZone(defaultDestinationZone)
    setWeight("1.5")
    setError(null)
    setResult(null)
  }, [open, defaultChannelCode, defaultDestinationZone])

  const channelOptions: ComboboxOption[] = useMemo(
    () =>
      (channels ?? []).map((c) => ({
        value: c.code,
        label: `${c.name}（${c.carrier}）`,
      })),
    [channels],
  )

  const w = Number(weight)
  const valid =
    channelCode.trim() !== "" && destinationZone.trim() !== "" && Number.isFinite(w) && w > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const res = await calculateFreight({
        channelCode: channelCode.trim(),
        destinationZone: destinationZone.trim(),
        weight: w,
      })
      setResult(res)
    } catch (err) {
      setResult(null)
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>运费试算</DialogTitle>
          <DialogDescription>
            输入物流渠道、目的区域与包裹重量，试算匹配模板费用。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <span className="text-sm font-medium">物流渠道 *</span>
            <Combobox
              options={channelOptions}
              value={channelCode}
              onChange={setChannelCode}
              placeholder="选择物流渠道"
              emptyText="暂无物流渠道"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="calc-zone"
              label="目的区域"
              required
              value={destinationZone}
              onChange={setDestinationZone}
              placeholder="US-WEST"
            />
            <Field
              id="calc-weight"
              label="重量（kg）"
              required
              type="number"
              min="0.01"
              step="0.01"
              value={weight}
              onChange={setWeight}
            />
          </div>

          {result && (
            <div className="bg-b2-paper space-y-1 rounded-lg border px-4 py-3 text-sm">
              <div className="flex items-center justify-between">
                <span className="text-muted-foreground">匹配模板</span>
                <span className="font-mono font-medium">{result.templateCode}</span>
              </div>
              <div className="flex items-center justify-between">
                <span className="text-muted-foreground">试算运费</span>
                <span className="text-b2-accent font-mono text-base font-bold">
                  {formatMoney(result.freight)}
                </span>
              </div>
            </div>
          )}

          {error && (
            <div className="border-destructive/30 bg-destructive/5 text-destructive rounded-lg border px-3 py-2 text-sm">
              {error}
            </div>
          )}

          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              关闭
            </Button>
            <Button type="submit" disabled={submitting || !valid}>
              {submitting ? "计算中…" : "立即试算"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
