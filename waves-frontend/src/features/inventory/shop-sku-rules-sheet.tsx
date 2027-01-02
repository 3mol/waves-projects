import { PermissionGate } from "@/components/auth/permission-gate"
import { Combobox } from "@/components/form/combobox"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import { AuditTimeCell, B2Badge } from "@/features/common/b2"
import { ApiError } from "@/lib/api/client"
import { deleteShopSkuInventoryRule, upsertShopSkuInventoryRule } from "@/lib/api/inventory"
import { useShopSkuInventoryRuleList, useSkuOptions } from "@/lib/queries/use-inventory"
import type { LogicalStockMode, ShopSkuInventoryRuleResponse } from "@/lib/schemas/inventory"
import { useQueryClient } from "@tanstack/react-query"
import { Trash2Icon } from "lucide-react"
import { useCallback, useEffect, useState } from "react"
import { toast } from "sonner"

const MODE_OVERRIDE_LABELS: Record<string, string> = {
  DISABLED: "不开启",
  EXCLUSIVE: "店铺独占",
  SHARED_POOL: "共享池按比例",
}

export function ShopSkuRulesSheet({
  shopCode,
  open,
  onOpenChange,
}: {
  shopCode: string
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const skuRulesQuery = useShopSkuInventoryRuleList(shopCode, undefined, open && Boolean(shopCode))
  const skuOptionsQuery = useSkuOptions(open)

  const [skuCode, setSkuCode] = useState("")
  const [modeOverride, setModeOverride] = useState<"" | LogicalStockMode>("")
  const [exclusiveQuota, setExclusiveQuota] = useState("")
  const [exclusivePriority, setExclusivePriority] = useState("100")
  const [shareRatioOverride, setShareRatioOverride] = useState("")
  const [safetyStockOverride, setSafetyStockOverride] = useState("")
  const [reportEnabledMode, setReportEnabledMode] = useState<"INHERIT" | "TRUE" | "FALSE">(
    "INHERIT",
  )
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const resetForm = useCallback(() => {
    setSkuCode("")
    setModeOverride("")
    setExclusiveQuota("")
    setExclusivePriority("100")
    setShareRatioOverride("")
    setSafetyStockOverride("")
    setReportEnabledMode("INHERIT")
    setError(null)
  }, [])

  useEffect(() => {
    if (!open || !shopCode) return
    resetForm()
  }, [open, shopCode, resetForm])

  function loadForEdit(rule: ShopSkuInventoryRuleResponse) {
    setSkuCode(rule.skuCode)
    setModeOverride(rule.modeOverride ?? "")
    setExclusiveQuota(rule.exclusiveQuota !== null ? String(rule.exclusiveQuota) : "")
    setExclusivePriority(String(rule.exclusivePriority))
    setShareRatioOverride(rule.shareRatioOverride !== null ? String(rule.shareRatioOverride) : "")
    setSafetyStockOverride(
      rule.safetyStockOverride !== null ? String(rule.safetyStockOverride) : "",
    )
    setReportEnabledMode(
      rule.reportEnabledOverride === null
        ? "INHERIT"
        : rule.reportEnabledOverride
          ? "TRUE"
          : "FALSE",
    )
    setError(null)
  }

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: ["inventory-shop-sku-rules"] })
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!shopCode || !skuCode.trim()) {
      setError("请选择或填写 SKU 编码")
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await upsertShopSkuInventoryRule(shopCode, skuCode.trim(), {
        modeOverride: modeOverride === "" ? null : modeOverride,
        exclusiveQuota: exclusiveQuota.trim() === "" ? null : Number(exclusiveQuota),
        exclusivePriority: exclusivePriority.trim() === "" ? 100 : Number(exclusivePriority),
        shareRatioOverride: shareRatioOverride.trim() === "" ? null : Number(shareRatioOverride),
        safetyStockOverride: safetyStockOverride.trim() === "" ? null : Number(safetyStockOverride),
        reportEnabledOverride:
          reportEnabledMode === "INHERIT" ? null : reportEnabledMode === "TRUE",
      })
      toast.success(`已保存 ${shopCode} / ${skuCode.trim()} 覆写规则`)
      resetForm()
      await refresh()
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "保存 SKU 覆写规则失败")
    } finally {
      setSubmitting(false)
    }
  }

  async function handleDelete(targetSku: string) {
    try {
      await deleteShopSkuInventoryRule(shopCode, targetSku)
      toast.success(`已清除 ${shopCode} / ${targetSku} 覆写规则`)
      if (skuCode === targetSku) resetForm()
      await refresh()
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "删除失败")
    }
  }

  const skuOptions = (skuOptionsQuery.data?.content ?? []).map((s) => ({
    value: s.skuCode,
    label: `${s.skuCode} · ${s.name}`,
  }))

  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent className="w-full sm:max-w-2xl overflow-y-auto">
        <SheetHeader>
          <SheetTitle>SKU 级渠道策略覆写 · {shopCode}</SheetTitle>
          <SheetDescription>
            针对单个产品 SKU
            覆写店铺默认逻辑库存模式、独占配额、共享比例或安全库存（留空项沿用店铺默认规则）
          </SheetDescription>
        </SheetHeader>

        <div className="mt-4 space-y-5">
          <div className="rounded-lg border p-3 space-y-2">
            <div className="text-xs font-semibold text-muted-foreground">已配置的 SKU 覆写</div>
            {skuRulesQuery.isLoading ? (
              <p className="text-xs text-muted-foreground">加载中...</p>
            ) : (skuRulesQuery.data ?? []).length === 0 ? (
              <p className="text-xs text-muted-foreground">
                暂无 SKU 级覆写，全部 SKU 沿用店铺默认规则
              </p>
            ) : (
              <div className="overflow-x-auto rounded-md border">
                <table className="w-full text-xs">
                  <thead className="bg-muted/50 text-left text-muted-foreground">
                    <tr>
                      <th className="px-2.5 py-2">SKU</th>
                      <th className="px-2.5 py-2">模式覆写</th>
                      <th className="px-2.5 py-2">独占配额 / 优先级</th>
                      <th className="px-2.5 py-2">比例</th>
                      <th className="px-2.5 py-2">安全库存</th>
                      <th className="px-2.5 py-2">自动上报</th>
                      <th className="px-2.5 py-2">时间</th>
                      <th className="px-2.5 py-2 text-right">操作</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y">
                    {(skuRulesQuery.data ?? []).map((item) => (
                      <tr key={item.skuCode}>
                        <td className="px-2.5 py-2 font-mono">{item.skuCode}</td>
                        <td className="px-2.5 py-2">
                          {item.modeOverride ? (
                            <B2Badge status={item.modeOverride} labels={MODE_OVERRIDE_LABELS} />
                          ) : (
                            <span className="text-muted-foreground">沿用店铺</span>
                          )}
                        </td>
                        <td className="px-2.5 py-2 font-mono">
                          {item.exclusiveQuota ?? "—"} / P{item.exclusivePriority}
                        </td>
                        <td className="px-2.5 py-2 font-mono">
                          {item.shareRatioOverride !== null ? item.shareRatioOverride : "沿用"}
                        </td>
                        <td className="px-2.5 py-2 font-mono">
                          {item.safetyStockOverride !== null ? item.safetyStockOverride : "沿用"}
                        </td>
                        <td className="px-2.5 py-2">
                          {item.reportEnabledOverride === null
                            ? "沿用"
                            : item.reportEnabledOverride
                              ? "开启"
                              : "关闭"}
                        </td>
                        <td className="px-2.5 py-2">
                          <AuditTimeCell createdAt={item.createdAt} updatedAt={item.updatedAt} />
                        </td>
                        <td className="px-2.5 py-2 text-right whitespace-nowrap">
                          <PermissionGate permission="inventory:shop_rule:write">
                            <Button
                              type="button"
                              variant="ghost"
                              size="sm"
                              className="h-7 px-2 text-xs"
                              onClick={() => loadForEdit(item)}
                            >
                              编辑
                            </Button>
                            <Button
                              type="button"
                              variant="ghost"
                              size="sm"
                              className="h-7 px-2 text-destructive hover:text-destructive"
                              onClick={() => void handleDelete(item.skuCode)}
                            >
                              <Trash2Icon className="size-3.5" />
                            </Button>
                          </PermissionGate>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>

          <PermissionGate permission="inventory:shop_rule:write">
            <form onSubmit={handleSubmit} className="rounded-lg border p-4 space-y-3">
              <div className="flex items-center justify-between">
                <div className="text-sm font-medium">新增 / 更新 SKU 覆写</div>
                {skuCode && (
                  <Button type="button" variant="ghost" size="sm" onClick={resetForm}>
                    重置表单
                  </Button>
                )}
              </div>

              <div className="space-y-1">
                <Label>产品 SKU *</Label>
                {skuOptions.length > 0 ? (
                  <Combobox
                    value={skuCode}
                    onChange={setSkuCode}
                    options={skuOptions}
                    placeholder="选择产品 SKU"
                    searchPlaceholder="搜索 SKU 编码或名称..."
                  />
                ) : (
                  <Input
                    value={skuCode}
                    onChange={(e) => setSkuCode(e.target.value)}
                    placeholder="SKU-001"
                    required
                  />
                )}
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                <div className="space-y-1">
                  <Label htmlFor="sku-rule-mode">逻辑模式覆写</Label>
                  <select
                    id="sku-rule-mode"
                    className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                    value={modeOverride}
                    onChange={(e) => setModeOverride(e.target.value as "" | LogicalStockMode)}
                  >
                    <option value="">沿用店铺默认</option>
                    <option value="DISABLED">不开启 (DISABLED)</option>
                    <option value="EXCLUSIVE">店铺独占 (EXCLUSIVE)</option>
                    <option value="SHARED_POOL">共享池按比例 (SHARED_POOL)</option>
                  </select>
                </div>

                <div className="space-y-1">
                  <Label htmlFor="sku-rule-report">自动上报覆写</Label>
                  <select
                    id="sku-rule-report"
                    className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                    value={reportEnabledMode}
                    onChange={(e) =>
                      setReportEnabledMode(e.target.value as "INHERIT" | "TRUE" | "FALSE")
                    }
                  >
                    <option value="INHERIT">沿用店铺默认</option>
                    <option value="TRUE">强制开启上报</option>
                    <option value="FALSE">强制关闭上报</option>
                  </select>
                </div>
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                <div className="space-y-1">
                  <Label htmlFor="sku-rule-quota">独占配额（EXCLUSIVE）</Label>
                  <Input
                    id="sku-rule-quota"
                    type="number"
                    min={0}
                    value={exclusiveQuota}
                    onChange={(e) => setExclusiveQuota(e.target.value)}
                    placeholder="留空按 0 处理"
                  />
                </div>
                <div className="space-y-1">
                  <Label htmlFor="sku-rule-priority">独占抢占优先级（越小越高）</Label>
                  <Input
                    id="sku-rule-priority"
                    type="number"
                    min={0}
                    value={exclusivePriority}
                    onChange={(e) => setExclusivePriority(e.target.value)}
                  />
                </div>
              </div>

              <div className="grid gap-3 sm:grid-cols-2">
                <div className="space-y-1">
                  <Label htmlFor="sku-rule-ratio">共享池分配比例覆写 (0, 1]</Label>
                  <Input
                    id="sku-rule-ratio"
                    type="number"
                    step="0.0001"
                    min="0.0001"
                    max="1"
                    value={shareRatioOverride}
                    onChange={(e) => setShareRatioOverride(e.target.value)}
                    placeholder="留空沿用店铺比例"
                  />
                </div>
                <div className="space-y-1">
                  <Label htmlFor="sku-rule-safety">安全库存覆写</Label>
                  <Input
                    id="sku-rule-safety"
                    type="number"
                    min={0}
                    value={safetyStockOverride}
                    onChange={(e) => setSafetyStockOverride(e.target.value)}
                    placeholder="留空沿用店铺安全库存"
                  />
                </div>
              </div>

              {error && <p className="text-xs text-destructive">{error}</p>}

              <div className="flex justify-end">
                <Button type="submit" size="sm" disabled={submitting}>
                  {submitting ? "保存中..." : "保存 SKU 覆写"}
                </Button>
              </div>
            </form>
          </PermissionGate>
        </div>
      </SheetContent>
    </Sheet>
  )
}
