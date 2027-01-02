import { PermissionGate } from "@/components/auth/permission-gate"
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
import { Label } from "@/components/ui/label"
import { AuditTimeCell, B2Badge, B2PageHeader } from "@/features/common/b2"
import { ShopSkuRulesSheet } from "@/features/inventory/shop-sku-rules-sheet"
import { ApiError } from "@/lib/api/client"
import { upsertShopInventoryRule } from "@/lib/api/inventory"
import { useActiveShops, useDictOptions } from "@/lib/queries/use-base"
import { useCrossPoolOverlaps, useShopInventoryRuleList } from "@/lib/queries/use-inventory"
import {
  type LogicalStockMode,
  type SellableStockSource,
  type ShopInventoryRuleResponse,
  detectSharedPoolRatioOverflow,
} from "@/lib/schemas/inventory"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute } from "@tanstack/react-router"
import { AlertTriangleIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/inventory/shop-rules/")({
  component: ShopInventoryRulesPage,
})

const MODE_LABELS: Record<LogicalStockMode, string> = {
  DISABLED: "不开启",
  EXCLUSIVE: "店铺独占",
  SHARED_POOL: "共享池按比例",
}

const SOURCE_LABELS: Record<SellableStockSource, string> = {
  CENTRAL: "中央/物理库存",
  LOGICAL: "店铺逻辑库存",
}

const REPORT_LABELS: Record<string, string> = {
  ON: "自动上报",
  OFF: "未开启",
}

function ShopInventoryRulesPage() {
  const queryClient = useQueryClient()
  const shopsQuery = useActiveShops()
  const rulesQuery = useShopInventoryRuleList()
  const overlapsQuery = useCrossPoolOverlaps()

  const [dialogOpen, setDialogOpen] = useState(false)
  const [editShopCode, setEditShopCode] = useState<string>("")
  const [editInitial, setEditInitial] = useState<ShopInventoryRuleResponse | null>(null)
  const [skuSheetShop, setSkuSheetShop] = useState<string>("")
  const [skuSheetOpen, setSkuSheetOpen] = useState(false)

  const rules = rulesQuery.data ?? []
  const ruleMap = new Map(rules.map((r) => [r.shopCode, r]))
  const shopCodes = Array.from(
    new Set([...(shopsQuery.data ?? []).map((s) => s.shopCode), ...rules.map((r) => r.shopCode)]),
  ).sort()

  const ratioOverflows = detectSharedPoolRatioOverflow(rules)
  const crossPoolOverlaps = overlapsQuery.data ?? []

  function openEdit(shopCode: string) {
    setEditShopCode(shopCode)
    setEditInitial(ruleMap.get(shopCode) ?? null)
    setDialogOpen(true)
  }

  function openSkuSheet(shopCode: string) {
    setSkuSheetShop(shopCode)
    setSkuSheetOpen(true)
  }

  function refresh() {
    void queryClient.invalidateQueries({ queryKey: ["inventory-shop-rules"] })
    void queryClient.invalidateQueries({ queryKey: ["inventory-channel-overlaps"] })
  }

  return (
    <div className="space-y-4">
      <B2PageHeader
        title="店铺库存上报规则"
        actions={
          <>
            <Button variant="outline" size="sm" asChild>
              <Link to="/inventory/channel-stock">渠道库存监控</Link>
            </Button>
            <PermissionGate permission="inventory:shop_rule:write">
              <Button
                onClick={() => {
                  setEditShopCode("")
                  setEditInitial(null)
                  setDialogOpen(true)
                }}
              >
                配置店铺规则
              </Button>
            </PermissionGate>
          </>
        }
      />

      {ratioOverflows.length > 0 && (
        <div className="rounded-xl border border-amber-200 bg-amber-50/80 px-4 py-3 text-xs text-amber-900 space-y-1">
          <div className="flex items-center gap-1.5 font-semibold">
            <AlertTriangleIcon className="size-4 text-amber-600" />
            同池共享比例和超限提醒（分配引擎将自动按比例归一化防止超卖，建议检查修正）
          </div>
          {ratioOverflows.map((w) => (
            <div key={w.scopeKey} className="font-mono">
              分池 [{w.scopeKey}] 比例合计 = {w.totalRatio}（&gt; 1.0），涉及店铺：
              {w.shopCodes.join(", ")}
            </div>
          ))}
        </div>
      )}

      {crossPoolOverlaps.length > 0 && (
        <div className="rounded-xl border border-amber-200 bg-amber-50/80 px-4 py-3 text-xs text-amber-900 space-y-1">
          <div className="flex items-center gap-1.5 font-semibold">
            <AlertTriangleIcon className="size-4 text-amber-600" />
            跨池物理仓重叠提示（同一物理仓被多个不同 scopeKey 逻辑池重复覆盖，存在超卖风险）
          </div>
          {crossPoolOverlaps.map((o) => (
            <div key={`${o.scopeKeyA}::${o.scopeKeyB}`} className="font-mono">
              [{o.scopeKeyA}]（{o.shopCodesA.join(", ")}）与 [{o.scopeKeyB}]（
              {o.shopCodesB.join(", ")}）共享启用仓：{o.overlappingWarehouseCodes.join(", ")}
            </div>
          ))}
        </div>
      )}

      <div className="rounded-lg border bg-card p-4">
        {rulesQuery.isLoading || shopsQuery.isLoading ? (
          <p className="text-sm text-muted-foreground">加载中...</p>
        ) : shopCodes.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            暂无启用中的店铺或已配置规则，请先在「基础数据 → 店铺管理」创建店铺
          </p>
        ) : (
          <div className="overflow-x-auto rounded-md border">
            <table className="w-full text-sm">
              <thead className="bg-muted/50 text-left text-xs text-muted-foreground">
                <tr>
                  <th className="px-3 py-2">店铺编码</th>
                  <th className="px-3 py-2">逻辑库存模式</th>
                  <th className="px-3 py-2">共享池比例</th>
                  <th className="px-3 py-2">可售库存来源</th>
                  <th className="px-3 py-2">仓库区域</th>
                  <th className="px-3 py-2">安全库存</th>
                  <th className="px-3 py-2">自动上报</th>
                  <th className="px-3 py-2">时间</th>
                  <th className="px-3 py-2 text-right">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {shopCodes.map((code) => {
                  const rule = ruleMap.get(code)
                  return (
                    <tr key={code}>
                      <td className="px-3 py-2 font-mono text-xs">{code}</td>
                      <td className="px-3 py-2">
                        {rule ? MODE_LABELS[rule.logicalStockMode] : "不开启（默认）"}
                      </td>
                      <td className="px-3 py-2">
                        {rule?.logicalStockMode === "SHARED_POOL" ? rule.shareRatio : "-"}
                      </td>
                      <td className="px-3 py-2">
                        {rule ? SOURCE_LABELS[rule.sellableSource] : "中央/物理库存"}
                      </td>
                      <td className="px-3 py-2 font-mono text-xs">
                        {rule && rule.warehouseRegions.length > 0
                          ? rule.warehouseRegions.join(", ")
                          : "全部区域"}
                      </td>
                      <td className="px-3 py-2">{rule?.safetyStock ?? 0}</td>
                      <td className="px-3 py-2">
                        <B2Badge
                          status={rule?.reportEnabled ? "ON" : "OFF"}
                          labels={REPORT_LABELS}
                        />
                      </td>
                      <td className="px-3 py-2">
                        {rule?.configured ? (
                          <AuditTimeCell createdAt={rule.createdAt} updatedAt={rule.updatedAt} />
                        ) : (
                          <span className="text-muted-foreground text-xs">—</span>
                        )}
                      </td>
                      <td className="px-3 py-2 text-right whitespace-nowrap">
                        <PermissionGate permission="inventory:shop_rule:read">
                          <Button variant="ghost" size="sm" onClick={() => openSkuSheet(code)}>
                            SKU 覆写
                          </Button>
                        </PermissionGate>
                        <PermissionGate permission="inventory:shop_rule:write">
                          <Button variant="ghost" size="sm" onClick={() => openEdit(code)}>
                            配置
                          </Button>
                        </PermissionGate>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <ShopRuleDialog
        open={dialogOpen}
        onOpenChange={setDialogOpen}
        shopCode={editShopCode}
        initial={editInitial}
        onSaved={refresh}
      />

      <ShopSkuRulesSheet
        shopCode={skuSheetShop}
        open={skuSheetOpen}
        onOpenChange={setSkuSheetOpen}
      />
    </div>
  )
}

function ShopRuleDialog({
  open,
  onOpenChange,
  shopCode,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  shopCode: string
  initial: ShopInventoryRuleResponse | null
  onSaved: () => void
}) {
  const regionOptions = useDictOptions("WAREHOUSE_REGION", open)

  const [codeInput, setCodeInput] = useState("")
  const [logicalStockMode, setLogicalStockMode] = useState<LogicalStockMode>("DISABLED")
  const [shareRatio, setShareRatio] = useState("0")
  const [sellableSource, setSellableSource] = useState<SellableStockSource>("CENTRAL")
  const [selectedRegions, setSelectedRegions] = useState<string[]>([])
  const [warehouseCodesText, setWarehouseCodesText] = useState("")
  const [safetyStock, setSafetyStock] = useState(0)
  const [reportEnabled, setReportEnabled] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    setCodeInput(shopCode)
    if (initial) {
      setLogicalStockMode(initial.logicalStockMode)
      setShareRatio(String(initial.shareRatio))
      setSellableSource(initial.sellableSource)
      setSelectedRegions(initial.warehouseRegions)
      setWarehouseCodesText(initial.warehouseCodes.join(", "))
      setSafetyStock(initial.safetyStock)
      setReportEnabled(initial.reportEnabled)
    } else {
      setLogicalStockMode("DISABLED")
      setShareRatio("0")
      setSellableSource("CENTRAL")
      setSelectedRegions([])
      setWarehouseCodesText("")
      setSafetyStock(0)
      setReportEnabled(false)
    }
  }, [open, shopCode, initial])

  function toggleRegion(region: string) {
    setSelectedRegions((prev) =>
      prev.includes(region) ? prev.filter((r) => r !== region) : [...prev, region],
    )
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      const warehouseCodes = warehouseCodesText
        .split(",")
        .map((s) => s.trim())
        .filter(Boolean)
      await upsertShopInventoryRule(codeInput.trim(), {
        logicalStockMode,
        shareRatio: logicalStockMode === "SHARED_POOL" ? Number(shareRatio) : 0,
        sellableSource,
        warehouseRegions: selectedRegions,
        warehouseCodes,
        safetyStock,
        reportEnabled,
      })
      toast.success("店铺库存规则已保存")
      onSaved()
      onOpenChange(false)
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "保存失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>配置店铺库存上报规则</DialogTitle>
          <DialogDescription>
            逻辑库存为「不开启」时，可售库存来源必须为「中央/物理库存」
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="rule-shop-code">店铺编码 *</Label>
            <Input
              id="rule-shop-code"
              value={codeInput}
              onChange={(e) => setCodeInput(e.target.value)}
              disabled={Boolean(shopCode)}
              placeholder="AMZ-US-01"
              required
            />
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="space-y-1">
              <Label htmlFor="rule-mode">逻辑库存模式</Label>
              <select
                id="rule-mode"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={logicalStockMode}
                onChange={(e) => {
                  const next = e.target.value as LogicalStockMode
                  setLogicalStockMode(next)
                  if (next === "DISABLED") setSellableSource("CENTRAL")
                }}
              >
                <option value="DISABLED">不开启</option>
                <option value="EXCLUSIVE">店铺独占</option>
                <option value="SHARED_POOL">共享池按比例</option>
              </select>
            </div>
            <div className="space-y-1">
              <Label htmlFor="rule-source">可售库存来源</Label>
              <select
                id="rule-source"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={sellableSource}
                onChange={(e) => setSellableSource(e.target.value as SellableStockSource)}
              >
                <option value="CENTRAL">中央/物理库存</option>
                <option value="LOGICAL" disabled={logicalStockMode === "DISABLED"}>
                  店铺逻辑库存
                </option>
              </select>
            </div>
          </div>
          {logicalStockMode === "SHARED_POOL" && (
            <div className="space-y-1">
              <Label htmlFor="rule-ratio">共享池分配比例 (0 ~ 1) *</Label>
              <Input
                id="rule-ratio"
                type="number"
                step="0.01"
                min="0.01"
                max="1"
                value={shareRatio}
                onChange={(e) => setShareRatio(e.target.value)}
                required
              />
            </div>
          )}
          <div className="space-y-1">
            <Label>限定仓库区域（留空表示全部区域）</Label>
            <div className="flex flex-wrap gap-2">
              {(regionOptions.data ?? []).map((opt) => (
                <label key={opt.code} className="flex items-center gap-1.5 text-xs">
                  <input
                    type="checkbox"
                    checked={selectedRegions.includes(opt.code)}
                    onChange={() => toggleRegion(opt.code)}
                  />
                  <span>
                    {opt.code} ({opt.label})
                  </span>
                </label>
              ))}
            </div>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="space-y-1">
              <Label htmlFor="rule-wh-codes">指定仓库白名单（逗号分隔）</Label>
              <Input
                id="rule-wh-codes"
                value={warehouseCodesText}
                onChange={(e) => setWarehouseCodesText(e.target.value)}
                placeholder="WH-US-1, WH-US-2"
              />
            </div>
            <div className="space-y-1">
              <Label htmlFor="rule-safety">安全库存缓冲</Label>
              <Input
                id="rule-safety"
                type="number"
                min={0}
                value={safetyStock}
                onChange={(e) => setSafetyStock(Number(e.target.value))}
              />
            </div>
          </div>
          <label className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={reportEnabled}
              onChange={(e) => setReportEnabled(e.target.checked)}
            />
            <span>开启平台可售数量自动上报</span>
          </label>
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存规则"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
