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
import { Label } from "@/components/ui/label"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ApiError } from "@/lib/api/client"
import { createInboundOrder, createOutboundOrder } from "@/lib/api/inventory"
import { useSkuOptions, useWarehouseOptions } from "@/lib/queries/use-inventory"
import {
  InboundSourceTypeLabels,
  InboundSourceTypeSchema,
  OutboundSourceTypeLabels,
  OutboundSourceTypeSchema,
} from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

type ItemRow = { key: number; skuCode: string; quantity: number }

function defaultDocCode(prefix: string): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `${prefix}-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

interface StockOrderDialogConfig {
  title: string
  description: string
  codeLabel: string
  codePrefix: string
  sourceOptions: readonly string[]
  sourceLabels: Record<string, string>
  defaultSourceType: string
  submitLabel: string
  onSubmit: (payload: {
    code: string
    warehouseCode: string
    sourceType: string
    sourceCode: string
    items: { skuCode: string; quantity: number }[]
  }) => Promise<unknown>
  invalidateKeys: readonly (readonly string[])[]
  successText: (code: string) => string
}

function StockOrderCreateDialog({
  open,
  onOpenChange,
  config,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  config: StockOrderDialogConfig
}) {
  const queryClient = useQueryClient()
  const { data: warehousePage } = useWarehouseOptions(open)
  const { data: skuPage } = useSkuOptions(open)

  const [code, setCode] = useState("")
  const [warehouseCode, setWarehouseCode] = useState("")
  const [sourceType, setSourceType] = useState(config.defaultSourceType)
  const [sourceCode, setSourceCode] = useState("")
  const [items, setItems] = useState<ItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setCode(defaultDocCode(config.codePrefix))
    setWarehouseCode("")
    setSourceType(config.defaultSourceType)
    setSourceCode("")
    setItems([{ key: Date.now(), skuCode: "", quantity: 1 }])
    setError(null)
  }, [open, config.codePrefix, config.defaultSourceType])

  const warehouseOptions: ComboboxOption[] = useMemo(
    () =>
      (warehousePage?.content ?? [])
        .filter((w) => w.status === 1)
        .map((w) => ({ value: w.code, label: `${w.name} (${w.code})` })),
    [warehousePage],
  )

  const skuOptions: ComboboxOption[] = useMemo(
    () =>
      (skuPage?.content ?? []).map((s) => ({
        value: s.skuCode,
        label: `${s.name} (${s.skuCode})`,
      })),
    [skuPage],
  )

  const validItems = items.filter((it) => it.skuCode.trim() !== "" && it.quantity >= 1)
  const valid = code.trim() !== "" && warehouseCode !== "" && validItems.length > 0

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      const trimmedCode = code.trim()
      await config.onSubmit({
        code: trimmedCode,
        warehouseCode,
        sourceType,
        sourceCode: sourceCode.trim(),
        items: validItems.map((it) => ({ skuCode: it.skuCode.trim(), quantity: it.quantity })),
      })
      toast.success(config.successText(trimmedCode))
      onOpenChange(false)
      await Promise.all(
        config.invalidateKeys.map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      )
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-2xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{config.title}</DialogTitle>
          <DialogDescription>{config.description}</DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="stock-order-code"
              label={config.codeLabel}
              required
              value={code}
              onChange={setCode}
            />
            <div className="space-y-1.5">
              <Label>
                仓库<span className="text-destructive ml-0.5">*</span>
              </Label>
              <Combobox
                options={warehouseOptions}
                value={warehouseCode}
                onChange={setWarehouseCode}
                placeholder="选择启用仓库"
                emptyText="暂无启用仓库"
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="stock-order-source-type">来源类型</Label>
              <select
                id="stock-order-source-type"
                value={sourceType}
                onChange={(e) => setSourceType(e.target.value)}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                {config.sourceOptions.map((opt) => (
                  <option key={opt} value={opt}>
                    {config.sourceLabels[opt] ?? opt}
                  </option>
                ))}
              </select>
            </div>
            <Field
              id="stock-order-source-code"
              label="来源单号（可选）"
              value={sourceCode}
              onChange={setSourceCode}
              placeholder="关联业务单号"
            />
          </div>

          <div>
            <div className="mb-2 flex items-center justify-between">
              <h4 className="text-sm font-medium">SKU 明细</h4>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() =>
                  setItems((its) => [
                    ...its,
                    { key: Date.now() + its.length, skuCode: "", quantity: 1 },
                  ])
                }
              >
                <PlusIcon className="size-4" /> 加一行
              </Button>
            </div>
            <div className="rounded-md border">
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>SKU</TableHead>
                    <TableHead className="w-28">数量</TableHead>
                    <TableHead className="w-10" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {items.map((it) => (
                    <TableRow key={it.key}>
                      <TableCell className="p-1.5">
                        <Combobox
                          options={skuOptions}
                          value={it.skuCode}
                          onChange={(val) =>
                            setItems((its) =>
                              its.map((x) => (x.key === it.key ? { ...x, skuCode: val } : x)),
                            )
                          }
                          placeholder="选择 SKU"
                          emptyText="暂无 SKU（请先在商品域建码）"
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

          {error && <p className="text-destructive text-sm">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "创建中…" : config.submitLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

const INBOUND_CONFIG: StockOrderDialogConfig = {
  title: "新建入库单",
  description:
    "创建为 PROCESSING 进行中状态，确认入库后增加仓库可用库存；TRANSFER 类型创建即记在途",
  codeLabel: "入库单号",
  codePrefix: "IB-MAN",
  sourceOptions: InboundSourceTypeSchema.options,
  sourceLabels: InboundSourceTypeLabels,
  defaultSourceType: "MANUAL",
  submitLabel: "创建入库单",
  invalidateKeys: [["inbound-order"], ["inventory"], ["inventory-transaction"]],
  successText: (code) => `入库单 ${code} 已创建`,
  onSubmit: (p) =>
    createInboundOrder({
      inboundOrderCode: p.code,
      warehouseCode: p.warehouseCode,
      sourceType: p.sourceType as (typeof InboundSourceTypeSchema.options)[number],
      sourceCode: p.sourceCode,
      items: p.items,
    }),
}

const OUTBOUND_CONFIG: StockOrderDialogConfig = {
  title: "新建出库单",
  description:
    "SALES_ORDER / TRANSFER 类型创建即锁定可用库存；MANUAL / PURCHASE_RETURN 在确认出库时直接扣减可用库存",
  codeLabel: "出库单号",
  codePrefix: "OB-MAN",
  sourceOptions: OutboundSourceTypeSchema.options,
  sourceLabels: OutboundSourceTypeLabels,
  defaultSourceType: "MANUAL",
  submitLabel: "创建出库单",
  invalidateKeys: [["outbound-order"], ["inventory"], ["inventory-transaction"]],
  successText: (code) => `出库单 ${code} 已创建`,
  onSubmit: (p) =>
    createOutboundOrder({
      outboundOrderCode: p.code,
      warehouseCode: p.warehouseCode,
      sourceType: p.sourceType as (typeof OutboundSourceTypeSchema.options)[number],
      sourceCode: p.sourceCode,
      items: p.items,
    }),
}

export function InboundOrderCreateDialog(props: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  return <StockOrderCreateDialog {...props} config={INBOUND_CONFIG} />
}

export function OutboundOrderCreateDialog(props: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  return <StockOrderCreateDialog {...props} config={OUTBOUND_CONFIG} />
}
