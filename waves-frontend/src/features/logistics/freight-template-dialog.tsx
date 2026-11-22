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
import { createFreightTemplate, updateFreightTemplate } from "@/lib/api/logistics"
import { useLogisticsChannelOptions } from "@/lib/queries/use-logistics"
import type { FreightTemplateResponse } from "@/lib/schemas/logistics"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

function defaultFtCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `FT-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function FreightTemplateDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial?: FreightTemplateResponse | null
}) {
  const isEdit = Boolean(initial)
  const queryClient = useQueryClient()
  const { data: channels } = useLogisticsChannelOptions(open)

  const [code, setCode] = useState("")
  const [channelCode, setChannelCode] = useState("")
  const [destinationZone, setDestinationZone] = useState("")
  const [firstWeight, setFirstWeight] = useState("0.5")
  const [firstWeightPrice, setFirstWeightPrice] = useState("20")
  const [additionalWeight, setAdditionalWeight] = useState("0.5")
  const [additionalWeightPrice, setAdditionalWeightPrice] = useState("10")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setChannelCode(initial.channelCode)
      setDestinationZone(initial.destinationZone)
      setFirstWeight(String(initial.firstWeight))
      setFirstWeightPrice(String(initial.firstWeightPrice))
      setAdditionalWeight(String(initial.additionalWeight))
      setAdditionalWeightPrice(String(initial.additionalWeightPrice))
    } else {
      setCode(defaultFtCode())
      setChannelCode("")
      setDestinationZone("")
      setFirstWeight("0.5")
      setFirstWeightPrice("20")
      setAdditionalWeight("0.5")
      setAdditionalWeightPrice("10")
    }
  }, [open, initial])

  const channelOptions: ComboboxOption[] = useMemo(() => {
    const list = (channels ?? []).map((c) => ({
      value: c.code,
      label: `${c.name}（${c.carrier}）`,
    }))
    if (initial && !list.some((o) => o.value === initial.channelCode)) {
      list.unshift({ value: initial.channelCode, label: initial.channelCode })
    }
    return list
  }, [channels, initial])

  const fw = Number(firstWeight)
  const fwp = Number(firstWeightPrice)
  const aw = Number(additionalWeight)
  const awp = Number(additionalWeightPrice)

  const numbersValid =
    Number.isFinite(fw) &&
    fw > 0 &&
    Number.isFinite(fwp) &&
    fwp > 0 &&
    Number.isFinite(aw) &&
    aw > 0 &&
    Number.isFinite(awp) &&
    awp >= 0

  const valid =
    (isEdit ||
      (code.trim() !== "" && channelCode.trim() !== "" && destinationZone.trim() !== "")) &&
    numbersValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateFreightTemplate(initial.code, {
          firstWeight: fw,
          firstWeightPrice: fwp,
          additionalWeight: aw,
          additionalWeightPrice: awp,
        })
        toast.success(`运费模板 ${initial.code} 已更新`)
      } else {
        await createFreightTemplate({
          code: code.trim(),
          channelCode: channelCode.trim(),
          destinationZone: destinationZone.trim(),
          firstWeight: fw,
          firstWeightPrice: fwp,
          additionalWeight: aw,
          additionalWeightPrice: awp,
        })
        toast.success(`运费模板 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["freight-template"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>{isEdit ? `编辑运费模板 · ${initial?.code}` : "新建运费模板"}</DialogTitle>
          <DialogDescription>
            {isEdit
              ? "修改首重与续重计费参数（渠道与目的区域创建后不可变更）。"
              : "为物流渠道与目的区域配置首重及续重运费，用于运单自动算费。"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ft-code"
              label="模板编码"
              required
              disabled={isEdit}
              value={code}
              onChange={setCode}
              placeholder="FT-US-01"
            />
            <Field
              id="ft-zone"
              label="目的区域"
              required
              disabled={isEdit}
              value={destinationZone}
              onChange={setDestinationZone}
              placeholder="US-WEST / EU / EAST-US"
            />
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">物流渠道 *</span>
            <Combobox
              options={channelOptions}
              value={channelCode}
              onChange={setChannelCode}
              disabled={isEdit}
              placeholder="选择物流渠道"
              emptyText="暂无物流渠道（请先在「物流渠道」创建）"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ft-fw"
              label="首重（kg，> 0）"
              required
              type="number"
              min="0.01"
              step="0.01"
              value={firstWeight}
              onChange={setFirstWeight}
            />
            <Field
              id="ft-fwp"
              label="首重运费（¥，> 0）"
              required
              type="number"
              min="0.01"
              step="0.01"
              value={firstWeightPrice}
              onChange={setFirstWeightPrice}
            />
            <Field
              id="ft-aw"
              label="续重单位（kg，> 0）"
              required
              type="number"
              min="0.01"
              step="0.01"
              value={additionalWeight}
              onChange={setAdditionalWeight}
            />
            <Field
              id="ft-awp"
              label="续重运费（¥，≥ 0）"
              required
              type="number"
              min="0"
              step="0.01"
              value={additionalWeightPrice}
              onChange={setAdditionalWeightPrice}
            />
          </div>

          {error && (
            <div className="border-destructive/30 bg-destructive/5 text-destructive rounded-lg border px-3 py-2 text-sm">
              {error}
            </div>
          )}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button type="submit" disabled={submitting || !valid}>
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建模板"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
