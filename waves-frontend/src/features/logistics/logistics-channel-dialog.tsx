import { Combobox, type ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { ApiError } from "@/lib/api/client"
import { createLogisticsChannel, updateLogisticsChannel } from "@/lib/api/logistics"
import { ChannelTypeLabels, ChannelTypeSchema } from "@/lib/schemas/common"
import type { LogisticsChannelResponse } from "@/lib/schemas/logistics"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type ChannelType = z.infer<typeof ChannelTypeSchema>

function defaultChannelCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `CH-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function LogisticsChannelDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial?: LogisticsChannelResponse | null
}) {
  const isEdit = Boolean(initial)
  const queryClient = useQueryClient()

  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [carrier, setCarrier] = useState("")
  const [type, setType] = useState<ChannelType>("INTERNATIONAL_EXPRESS")
  const [attrsText, setAttrsText] = useState("")
  const [enabled, setEnabled] = useState(true)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
      setCarrier(initial.carrier)
      setType(initial.type)
      setAttrsText(initial.supportedLogisticsAttributes.join(", "))
      setEnabled(initial.enabled)
    } else {
      setCode(defaultChannelCode())
      setName("")
      setCarrier("")
      setType("INTERNATIONAL_EXPRESS")
      setAttrsText("")
      setEnabled(true)
    }
  }, [open, initial])

  const typeOptions: ComboboxOption[] = useMemo(
    () =>
      ChannelTypeSchema.options.map((t) => ({
        value: t,
        label: ChannelTypeLabels[t] ?? t,
      })),
    [],
  )

  const valid =
    (isEdit || code.trim() !== "") && name.trim() !== "" && carrier.trim() !== "" && type !== null

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    const supportedLogisticsAttributes = Array.from(
      new Set(
        attrsText
          .split(/[,，\n]/)
          .map((s) => s.trim())
          .filter(Boolean),
      ),
    )
    try {
      if (isEdit && initial) {
        await updateLogisticsChannel(initial.code, {
          name: name.trim(),
          carrier: carrier.trim(),
          type,
          supportedLogisticsAttributes,
          enabled,
        })
        toast.success(`物流渠道 ${initial.code} 已更新`)
      } else {
        await createLogisticsChannel({
          code: code.trim(),
          name: name.trim(),
          carrier: carrier.trim(),
          type,
          supportedLogisticsAttributes,
          enabled,
        })
        toast.success(`物流渠道 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["logistics-channel"] })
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
          <DialogTitle>{isEdit ? `编辑物流渠道 · ${initial?.code}` : "新建物流渠道"}</DialogTitle>
          <DialogDescription>
            {isEdit
              ? "修改渠道名称、承运商、渠道类型及支持属性。"
              : "配置承运商渠道与支持的物流属性，供包裹交接与调拨发运选用。"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ch-code"
              label="渠道编码"
              required
              disabled={isEdit}
              value={code}
              onChange={setCode}
              placeholder="CH-DHL-01"
            />
            <Field
              id="ch-name"
              label="渠道名称"
              required
              value={name}
              onChange={setName}
              placeholder="DHL 国际快递"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="ch-carrier"
              label="承运商"
              required
              value={carrier}
              onChange={setCarrier}
              placeholder="DHL / YTO / FEDEX"
            />
            <div className="space-y-1.5">
              <span className="text-sm font-medium">渠道类型 *</span>
              <Combobox
                options={typeOptions}
                value={type}
                onChange={(v) => setType((v as ChannelType) || "INTERNATIONAL_EXPRESS")}
                placeholder="选择渠道类型"
              />
            </div>
          </div>

          <div className="space-y-1.5">
            <span className="text-sm font-medium">支持物流属性（可选，逗号分隔）</span>
            <Input
              value={attrsText}
              onChange={(e) => setAttrsText(e.target.value)}
              placeholder="如：BATTERY, LIQUID, FRAGILE（留空表示不限制）"
            />
          </div>

          <label htmlFor="ch-enabled" className="flex cursor-pointer items-center gap-2 text-sm">
            <Checkbox
              id="ch-enabled"
              checked={enabled}
              onCheckedChange={(v) => setEnabled(v === true)}
            />
            <span>启用此渠道</span>
          </label>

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
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建渠道"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
