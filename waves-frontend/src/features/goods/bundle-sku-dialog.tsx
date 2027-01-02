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
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ApiError } from "@/lib/api/client"
import { createBundleSku } from "@/lib/api/goods"
import { useAllSkus } from "@/lib/queries/use-goods"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import { GoodsImageField } from "./goods-image-field"

type ComponentRow = {
  key: number
  componentSkuId: string
  quantity: number
}

export function BundleSkuDialog({
  open,
  onOpenChange,
  spuOptions,
  defaultSpuCode,
  lockSpu,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  spuOptions: ComboboxOption[]
  defaultSpuCode?: string
  lockSpu?: boolean
}) {
  const queryClient = useQueryClient()
  const { data: allSkus } = useAllSkus()

  const [spuCode, setSpuCode] = useState("")
  const [skuCode, setSkuCode] = useState("")
  const [name, setName] = useState("")
  const [price, setPrice] = useState("")
  const [images, setImages] = useState("")
  const [rows, setRows] = useState<ComponentRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setSpuCode(defaultSpuCode ?? "")
    setSkuCode("")
    setName("")
    setPrice("")
    setImages("")
    setRows([{ key: Date.now(), componentSkuId: "", quantity: 1 }])
    setError(null)
  }, [open, defaultSpuCode])

  const singleSkuOptions: ComboboxOption[] = useMemo(
    () =>
      (allSkus ?? [])
        .filter((s) => s.type === "SINGLE" && s.id != null)
        .map((s) => ({
          value: String(s.id),
          label: `${s.name} · ${s.skuCode}`,
        })),
    [allSkus],
  )

  const selectedIds = rows.map((r) => r.componentSkuId).filter(Boolean)
  const hasDuplicate = new Set(selectedIds).size !== selectedIds.length

  const parsedPrice = Number(price)
  const priceValid = price.trim() !== "" && Number.isFinite(parsedPrice) && parsedPrice >= 0
  const allRowsComplete =
    rows.length > 0 && rows.every((r) => r.componentSkuId !== "" && r.quantity >= 1)
  const valid = Boolean(
    spuCode && skuCode.trim() && name.trim() && priceValid && allRowsComplete && !hasDuplicate,
  )

  function updateRow(key: number, patch: Partial<ComponentRow>) {
    setRows((prev) => prev.map((r) => (r.key === key ? { ...r, ...patch } : r)))
  }

  function addRow() {
    setRows((prev) => [...prev, { key: Date.now() + prev.length, componentSkuId: "", quantity: 1 }])
  }

  function removeRow(key: number) {
    setRows((prev) => (prev.length <= 1 ? prev : prev.filter((r) => r.key !== key)))
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await createBundleSku({
        spuCode,
        skuCode: skuCode.trim(),
        name: name.trim(),
        price: parsedPrice,
        images: images.trim(),
        components: rows.map((r) => ({
          componentSkuId: Number(r.componentSkuId),
          quantity: r.quantity,
        })),
      })
      toast.success("组合 SKU 已创建")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["sku"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-2xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>新建组合 SKU</DialogTitle>
          <DialogDescription>
            选择所属 SPU 并组合至少一个单品 SKU（不支持嵌套组合品）
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <Field
              id="bundle-sku-code"
              label="组合 SKU 编码"
              required
              value={skuCode}
              onChange={setSkuCode}
              placeholder="SKU-BDL-001"
            />
            <Field
              id="bundle-sku-name"
              label="组合 SKU 名称"
              required
              value={name}
              onChange={setName}
            />
          </div>

          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">所属 SPU *</span>
              <Combobox
                options={spuOptions}
                value={spuCode}
                onChange={setSpuCode}
                placeholder="选择 SPU"
                emptyText="无 SPU（请先创建）"
                disabled={lockSpu}
              />
            </div>
            <Field
              id="bundle-price"
              label="组合售价"
              type="number"
              required
              min={0}
              step="0.01"
              value={price}
              onChange={setPrice}
            />
          </div>

          <GoodsImageField
            id="bundle-sku-images"
            label="SKU 图片（可填多个，逗号分隔 URL）"
            value={images}
            onChange={setImages}
          />

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">组件单品明细 *</span>
              <Button type="button" variant="outline" size="sm" onClick={addRow}>
                <PlusIcon className="size-3.5" />
                添加组件
              </Button>
            </div>
            <div className="overflow-hidden rounded-lg border">
              <Table>
                <TableHeader>
                  <TableRow className="bg-muted/50 hover:bg-muted/50">
                    <TableHead>单品 SKU</TableHead>
                    <TableHead className="w-28 text-right">数量</TableHead>
                    <TableHead className="w-12" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((r) => {
                    const usedByOther = new Set(
                      rows
                        .filter((other) => other.key !== r.key && other.componentSkuId !== "")
                        .map((other) => other.componentSkuId),
                    )
                    const rowOptions = singleSkuOptions.filter(
                      (opt) => opt.value === r.componentSkuId || !usedByOther.has(opt.value),
                    )
                    return (
                      <TableRow key={r.key}>
                        <TableCell>
                          <Combobox
                            options={rowOptions}
                            value={r.componentSkuId}
                            onChange={(v) => updateRow(r.key, { componentSkuId: v })}
                            placeholder="选择单品 SKU"
                            emptyText="暂无可选单品 SKU"
                          />
                        </TableCell>
                        <TableCell className="text-right">
                          <Input
                            type="number"
                            min={1}
                            value={r.quantity}
                            onChange={(e) =>
                              updateRow(r.key, {
                                quantity: Math.max(1, Number(e.target.value) || 1),
                              })
                            }
                            className="h-9 text-right font-mono"
                          />
                        </TableCell>
                        <TableCell className="text-right">
                          <Button
                            type="button"
                            variant="ghost"
                            size="icon"
                            className="size-8"
                            disabled={rows.length <= 1}
                            onClick={() => removeRow(r.key)}
                          >
                            <Trash2Icon className="size-4" />
                          </Button>
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </div>
            {hasDuplicate && (
              <p className="text-destructive text-xs">存在重复组件 SKU，请合并数量后提交</p>
            )}
          </div>

          {error && <p className="text-destructive text-sm">{error}</p>}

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
              {submitting ? "创建中…" : "创建组合 SKU"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
