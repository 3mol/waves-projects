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
import { createSalesOrder } from "@/lib/api/order"
import { useActiveShops } from "@/lib/queries/use-base"
import { useAllSkus, useGoodsByShop } from "@/lib/queries/use-goods"
import { SalesPlatformLabels, SalesPlatformSchema } from "@/lib/schemas/common"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, Trash2Icon } from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type SalesPlatform = z.infer<typeof SalesPlatformSchema>

type SoItemRow = {
  key: number
  platformSku: string
  quantity: number
  unitPrice: string
}

function defaultSoCode(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, "0")
  return `SO-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
}

export function SalesOrderCreateDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const { data: activeShops } = useActiveShops(open)
  const { data: allSkus } = useAllSkus()

  const [code, setCode] = useState("")
  const [shopCode, setShopCode] = useState("")
  const [salesPlatform, setSalesPlatform] = useState<SalesPlatform>("INDEPENDENT")
  const [platformOrderNo, setPlatformOrderNo] = useState("")
  const [rows, setRows] = useState<SoItemRow[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const { data: shopOnSaleGoods } = useGoodsByShop(
    shopCode || undefined,
    "ON_SALE",
    open && Boolean(shopCode),
  )

  useEffect(() => {
    if (!open) return
    setError(null)
    setCode(defaultSoCode())
    setShopCode("")
    setSalesPlatform("INDEPENDENT")
    setPlatformOrderNo("")
    setRows([{ key: Date.now(), platformSku: "", quantity: 1, unitPrice: "0" }])
  }, [open])

  const shopByCode = useMemo(
    () => new Map((activeShops ?? []).map((s) => [s.shopCode, s])),
    [activeShops],
  )

  const shopOptions: ComboboxOption[] = useMemo(
    () =>
      (activeShops ?? []).map((s) => ({
        value: s.shopCode,
        label: `${s.shopName}（${SalesPlatformLabels[s.salesPlatform] ?? s.salesPlatform}）`,
      })),
    [activeShops],
  )

  const platformOptions: ComboboxOption[] = useMemo(
    () => SalesPlatformSchema.options.map((p) => ({ value: p, label: SalesPlatformLabels[p] })),
    [],
  )

  const skuPriceMap = useMemo(
    () => new Map((allSkus ?? []).map((s) => [s.skuCode, String(s.price)])),
    [allSkus],
  )

  const eligibleGoods = useMemo(
    () => (shopOnSaleGoods ?? []).filter((g) => Boolean(g.relatedSkuCode?.trim())),
    [shopOnSaleGoods],
  )

  const goodsByPlatformSku = useMemo(
    () => new Map(eligibleGoods.map((g) => [g.platformSku, g])),
    [eligibleGoods],
  )

  const goodsOptions: ComboboxOption[] = useMemo(
    () =>
      eligibleGoods.map((g) => ({
        value: g.platformSku,
        label: `${g.name}（SKU: ${g.relatedSkuCode}）`,
      })),
    [eligibleGoods],
  )

  function handleShopChange(nextShopCode: string) {
    setShopCode(nextShopCode)
    const shop = shopByCode.get(nextShopCode)
    if (shop) {
      setSalesPlatform(shop.salesPlatform)
    }
    setRows((prev) => prev.map((r) => ({ ...r, platformSku: "", unitPrice: "0" })))
  }

  function updateRow(key: number, patch: Partial<SoItemRow>) {
    setRows((prev) => prev.map((r) => (r.key === key ? { ...r, ...patch } : r)))
  }

  function addRow() {
    setRows((prev) => [
      ...prev,
      { key: Date.now() + prev.length, platformSku: "", quantity: 1, unitPrice: "0" },
    ])
  }

  function removeRow(key: number) {
    setRows((prev) => (prev.length <= 1 ? prev : prev.filter((r) => r.key !== key)))
  }

  const totalAmount = rows.reduce((sum, r) => {
    const p = Number(r.unitPrice)
    if (!Number.isFinite(p) || p < 0 || r.quantity < 1) return sum
    return sum + p * r.quantity
  }, 0)

  const rowsValid =
    rows.length > 0 &&
    rows.every((r) => {
      const p = Number(r.unitPrice)
      return (
        r.platformSku.trim() !== "" &&
        r.quantity >= 1 &&
        r.unitPrice.trim() !== "" &&
        Number.isFinite(p) &&
        p >= 0
      )
    })

  const valid = code.trim() !== "" && shopCode.trim() !== "" && rowsValid

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      await createSalesOrder({
        salesOrderCode: code.trim(),
        platformOrderNo: platformOrderNo.trim(),
        shopCode: shopCode.trim(),
        salesPlatform,
        items: rows.map((r) => ({
          platformSku: r.platformSku,
          quantity: r.quantity,
          unitPrice: Number(r.unitPrice),
        })),
      })
      toast.success(`销售订单 ${code.trim()} 已创建`)
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["sales-order"] })
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90vh] max-w-3xl flex-col overflow-y-auto">
        <DialogHeader>
          <DialogTitle>手工建销售订单</DialogTitle>
          <DialogDescription>
            选择所属店铺后自动锁定销售平台并仅展示该店铺下在售且已关联 SKU
            的商品；切换店铺会重置已选商品。
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="so-code"
              label="销售单号"
              required
              value={code}
              onChange={setCode}
              placeholder="SO-20261122-001"
            />
            <Field
              id="so-platform-no"
              label="平台订单号"
              value={platformOrderNo}
              onChange={setPlatformOrderNo}
              placeholder="可选，如平台流水号"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">所属店铺 *</span>
              <Combobox
                options={shopOptions}
                value={shopCode}
                onChange={handleShopChange}
                placeholder="选择所属店铺"
                emptyText="暂无活跃店铺"
              />
            </div>
            <div className="space-y-1.5">
              <span className="text-sm font-medium">销售平台（随店铺锁定）</span>
              <Combobox
                options={platformOptions}
                value={shopCode ? salesPlatform : ""}
                onChange={() => {}}
                placeholder="选择店铺后自动填充"
                disabled
              />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-sm font-medium">订单商品明细 *</span>
              <Button type="button" variant="outline" size="sm" onClick={addRow}>
                <PlusIcon className="size-3.5" />
                添加明细
              </Button>
            </div>
            <div className="overflow-hidden rounded-lg border">
              <Table>
                <TableHeader>
                  <TableRow className="bg-muted/50 hover:bg-muted/50">
                    <TableHead>平台商品（在售）</TableHead>
                    <TableHead className="w-24 text-right">数量</TableHead>
                    <TableHead className="w-32 text-right">成交单价</TableHead>
                    <TableHead className="w-28 text-right">小计</TableHead>
                    <TableHead className="w-12" />
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {rows.map((r) => {
                    const usedByOther = new Set(
                      rows
                        .filter((other) => other.key !== r.key && other.platformSku !== "")
                        .map((other) => other.platformSku),
                    )
                    const rowOptions = goodsOptions.filter(
                      (opt) => opt.value === r.platformSku || !usedByOther.has(opt.value),
                    )
                    const subtotal = (Number(r.unitPrice) || 0) * r.quantity
                    return (
                      <TableRow key={r.key}>
                        <TableCell>
                          <Combobox
                            options={rowOptions}
                            value={r.platformSku}
                            disabled={!shopCode}
                            onChange={(platformSku) => {
                              const goods = goodsByPlatformSku.get(platformSku)
                              const defaultPrice = goods?.relatedSkuCode
                                ? skuPriceMap.get(goods.relatedSkuCode)
                                : undefined
                              updateRow(r.key, {
                                platformSku,
                                unitPrice: defaultPrice ?? r.unitPrice,
                              })
                            }}
                            placeholder={shopCode ? "选择在售平台商品" : "请先选择所属店铺"}
                            emptyText={`店铺 ${shopCode} 暂无在售商品（请先在「商品管理」上架并关联 SKU）`}
                          />
                        </TableCell>
                        <TableCell>
                          <Input
                            type="number"
                            min={1}
                            value={r.quantity}
                            onChange={(e) =>
                              updateRow(r.key, {
                                quantity: Math.max(1, Number(e.target.value) || 1),
                              })
                            }
                            className="h-8 text-right font-mono"
                          />
                        </TableCell>
                        <TableCell>
                          <Input
                            type="number"
                            min={0}
                            step="0.01"
                            value={r.unitPrice}
                            onChange={(e) => updateRow(r.key, { unitPrice: e.target.value })}
                            className="h-8 text-right font-mono"
                          />
                        </TableCell>
                        <TableCell className="text-right font-mono text-sm">
                          {formatMoney(subtotal)}
                        </TableCell>
                        <TableCell>
                          <Button
                            type="button"
                            variant="ghost"
                            size="icon"
                            className="size-8"
                            aria-label="删除行"
                            disabled={rows.length <= 1}
                            onClick={() => removeRow(r.key)}
                          >
                            <Trash2Icon className="text-muted-foreground size-3.5" />
                          </Button>
                        </TableCell>
                      </TableRow>
                    )
                  })}
                </TableBody>
              </Table>
            </div>
            <div className="text-muted-foreground flex justify-end text-sm">
              订单总额：
              <span className="text-foreground ml-1.5 font-mono font-semibold">
                {formatMoney(totalAmount)}
              </span>
            </div>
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
              {submitting ? "创建中…" : "创建销售订单"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
