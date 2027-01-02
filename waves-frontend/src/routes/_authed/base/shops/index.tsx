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
import {
  type SecretEditorState,
  ShopSecretConfigEditor,
  buildSecretConfigPayload,
  createEmptySecretEditorState,
  resetStateForPlatform,
} from "@/features/base/shop-secret-config-editor"
import { AuditTimeCell, B2Badge, B2PageHeader } from "@/features/common/b2"
import { createShop, updateShop, updateShopSecretConfig } from "@/lib/api/base"
import { ApiError } from "@/lib/api/client"
import { useDictOptions, useShopList } from "@/lib/queries/use-base"
import { SecretTypeLabels, type ShopResponse } from "@/lib/schemas/base"
import { SalesPlatformLabels, SalesPlatformSchema } from "@/lib/schemas/common"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useEffect, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

export const Route = createFileRoute("/_authed/base/shops/")({
  component: ShopManagementPage,
})

type SalesPlatform = z.infer<typeof SalesPlatformSchema>

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

const SECRET_AUTH_LABELS: Record<string, string> = {
  ON: "已授权",
  SUSPENDED: "已配置·未授权",
  OFF: "未配置",
}

function renderSecretStatus(shop: ShopResponse) {
  const cfg = shop.secretConfig
  const status = cfg.authorized ? "ON" : cfg.secret ? "SUSPENDED" : "OFF"
  const typeLabel = cfg.secret ? SecretTypeLabels[cfg.secret.type] : null
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      <B2Badge status={status} labels={SECRET_AUTH_LABELS} />
      {typeLabel && <span className="text-xs text-muted-foreground">{typeLabel}</span>}
    </div>
  )
}

function ShopManagementPage() {
  const queryClient = useQueryClient()
  const [platform, setPlatform] = useState<string>("")
  const [keyword, setKeyword] = useState("")
  const { content, total, isLoading, error } = useShopList({
    salesPlatform: platform || undefined,
    keyword,
  })
  const shops = content ?? []

  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<ShopResponse | null>(null)
  const [secretDialogOpen, setSecretDialogOpen] = useState(false)
  const [secretTarget, setSecretTarget] = useState<ShopResponse | null>(null)

  function openCreate() {
    setEditTarget(null)
    setDialogOpen(true)
  }

  function openEdit(shop: ShopResponse) {
    setEditTarget(shop)
    setDialogOpen(true)
  }

  function openSecretConfig(shop: ShopResponse) {
    setSecretTarget(shop)
    setSecretDialogOpen(true)
  }

  function refresh() {
    void queryClient.invalidateQueries({ queryKey: ["base-shops"] })
  }

  const errorMessage = error ? (error instanceof Error ? error.message : String(error)) : null

  return (
    <div className="space-y-4">
      <B2PageHeader
        title={`店铺管理（${total}）`}
        actions={
          <PermissionGate permission="base:shop:write">
            <Button onClick={openCreate}>新增店铺</Button>
          </PermissionGate>
        }
      />

      <div className="space-y-3 rounded-lg border bg-card p-4">
        <div className="flex flex-wrap items-center gap-2">
          <select
            className="h-9 rounded-md border bg-background px-3 text-sm"
            value={platform}
            onChange={(e) => setPlatform(e.target.value)}
          >
            <option value="">全部平台</option>
            {SalesPlatformSchema.options.map((p) => (
              <option key={p} value={p}>
                {SalesPlatformLabels[p] ?? p}
              </option>
            ))}
          </select>
          <Input
            className="h-9 max-w-[240px]"
            placeholder="按店铺编码或名称搜索"
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
          />
        </div>

        {errorMessage && <p className="text-sm text-destructive">{errorMessage}</p>}
        {isLoading ? (
          <p className="text-sm text-muted-foreground">加载中...</p>
        ) : shops.length === 0 ? (
          <p className="text-sm text-muted-foreground">暂无店铺数据</p>
        ) : (
          <div className="overflow-x-auto rounded-md border">
            <table className="w-full text-sm">
              <thead className="bg-muted/50 text-left text-xs text-muted-foreground">
                <tr>
                  <th className="px-3 py-2">店铺编码</th>
                  <th className="px-3 py-2">店铺名称</th>
                  <th className="px-3 py-2">销售平台</th>
                  <th className="px-3 py-2">站点国家</th>
                  <th className="px-3 py-2">授权状态</th>
                  <th className="px-3 py-2">状态</th>
                  <th className="px-3 py-2">时间</th>
                  <th className="px-3 py-2 text-right">操作</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {shops.map((shop) => (
                  <tr key={shop.shopCode}>
                    <td className="px-3 py-2 font-mono text-xs">{shop.shopCode}</td>
                    <td className="px-3 py-2">{shop.shopName}</td>
                    <td className="px-3 py-2">
                      {SalesPlatformLabels[shop.salesPlatform] ?? shop.salesPlatform}
                    </td>
                    <td className="px-3 py-2 font-mono text-xs">{shop.countryCode ?? "-"}</td>
                    <td className="px-3 py-2">{renderSecretStatus(shop)}</td>
                    <td className="px-3 py-2">
                      <B2Badge
                        status={shop.status === 1 ? "ENABLED" : "DISABLED"}
                        labels={STATUS_LABELS}
                      />
                    </td>
                    <td className="px-3 py-2">
                      <AuditTimeCell createdAt={shop.createdAt} updatedAt={shop.updatedAt} />
                    </td>
                    <td className="px-3 py-2 text-right">
                      <PermissionGate permission="base:shop:write">
                        <div className="inline-flex items-center gap-1">
                          <Button variant="ghost" size="sm" onClick={() => openSecretConfig(shop)}>
                            授权配置
                          </Button>
                          <Button variant="ghost" size="sm" onClick={() => openEdit(shop)}>
                            编辑
                          </Button>
                        </div>
                      </PermissionGate>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <ShopDialog
        open={dialogOpen}
        onOpenChange={setDialogOpen}
        initial={editTarget}
        onSaved={refresh}
      />

      <ShopSecretConfigDialog
        open={secretDialogOpen}
        onOpenChange={setSecretDialogOpen}
        shop={secretTarget}
        onSaved={refresh}
      />
    </div>
  )
}

function ShopSecretConfigDialog({
  open,
  onOpenChange,
  shop,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  shop: ShopResponse | null
  onSaved: () => void
}) {
  const [secretState, setSecretState] = useState<SecretEditorState>(() =>
    createEmptySecretEditorState("INDEPENDENT"),
  )
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open || !shop) return
    setError(null)
    setSecretState(createEmptySecretEditorState(shop.salesPlatform, shop.secretConfig))
  }, [open, shop])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!shop) return
    const built = buildSecretConfigPayload(secretState, shop.salesPlatform)
    if (!built.ok) {
      setError(built.error)
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await updateShopSecretConfig(shop.shopCode, built.config)
      toast.success("授权配置已保存并推送同步")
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
      <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>授权配置（{shop?.shopCode ?? ""}）</DialogTitle>
          <DialogDescription>
            {shop
              ? `${shop.shopName} · ${SalesPlatformLabels[shop.salesPlatform] ?? shop.salesPlatform}`
              : ""}
          </DialogDescription>
        </DialogHeader>
        {shop && (
          <form onSubmit={handleSubmit} className="space-y-4">
            <ShopSecretConfigEditor
              salesPlatform={shop.salesPlatform}
              value={secretState}
              onChange={setSecretState}
              existingSecret={shop.secretConfig.secret}
              idPrefix="secret-dialog"
            />
            {error && <p className="text-sm text-destructive">{error}</p>}
            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
                取消
              </Button>
              <Button type="submit" disabled={submitting}>
                {submitting ? "保存中..." : "保存配置"}
              </Button>
            </DialogFooter>
          </form>
        )}
      </DialogContent>
    </Dialog>
  )
}

function ShopDialog({
  open,
  onOpenChange,
  initial,
  onSaved,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: ShopResponse | null
  onSaved: () => void
}) {
  const isEdit = initial !== null
  const countryOptions = useDictOptions("COUNTRY_CODE", open)

  const [shopCode, setShopCode] = useState("")
  const [shopName, setShopName] = useState("")
  const [salesPlatform, setSalesPlatform] = useState<SalesPlatform>("AMAZON")
  const [countryCode, setCountryCode] = useState("")
  const [status, setStatus] = useState(1)
  const [secretState, setSecretState] = useState<SecretEditorState>(() =>
    createEmptySecretEditorState("AMAZON"),
  )
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setShopCode(initial.shopCode)
      setShopName(initial.shopName)
      setSalesPlatform(initial.salesPlatform)
      setCountryCode(initial.countryCode ?? "")
      setStatus(initial.status)
      setSecretState(createEmptySecretEditorState(initial.salesPlatform, initial.secretConfig))
    } else {
      setShopCode("")
      setShopName("")
      setSalesPlatform("AMAZON")
      setCountryCode("")
      setStatus(1)
      setSecretState(createEmptySecretEditorState("AMAZON"))
    }
  }, [open, initial])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const built = buildSecretConfigPayload(secretState, salesPlatform)
    if (!built.ok) {
      setError(built.error)
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateShop(initial.shopCode, {
          shopName,
          salesPlatform,
          countryCode: countryCode || null,
          status,
          secretConfig: built.config,
        })
        toast.success("店铺已更新")
      } else {
        await createShop({
          shopCode,
          shopName,
          salesPlatform,
          countryCode: countryCode || null,
          secretConfig: built.config,
        })
        toast.success("店铺已创建")
      }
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
      <DialogContent className="max-h-[85vh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>{isEdit ? "编辑店铺" : "新增店铺"}</DialogTitle>
          <DialogDescription>
            店铺编码全局唯一且自动转大写，国家二字码关联数据字典
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-3">
          <div className="space-y-1">
            <Label htmlFor="shop-code">店铺编码 *</Label>
            <Input
              id="shop-code"
              value={shopCode}
              onChange={(e) => setShopCode(e.target.value)}
              disabled={isEdit}
              placeholder="如 AMZ-US-01"
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="shop-name">店铺名称 *</Label>
            <Input
              id="shop-name"
              value={shopName}
              onChange={(e) => setShopName(e.target.value)}
              required
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor="shop-platform">销售平台 *</Label>
            <select
              id="shop-platform"
              className="h-9 w-full rounded-md border bg-background px-3 text-sm"
              value={salesPlatform}
              onChange={(e) => {
                const nextPlatform = e.target.value as SalesPlatform
                setSalesPlatform(nextPlatform)
                setSecretState((prev) => resetStateForPlatform(prev, nextPlatform))
              }}
            >
              {SalesPlatformSchema.options.map((p) => (
                <option key={p} value={p}>
                  {SalesPlatformLabels[p] ?? p}
                </option>
              ))}
            </select>
          </div>
          <div className="space-y-1">
            <Label htmlFor="shop-country">站点国家（二字码）</Label>
            <select
              id="shop-country"
              className="h-9 w-full rounded-md border bg-background px-3 text-sm"
              value={countryCode}
              onChange={(e) => setCountryCode(e.target.value)}
            >
              <option value="">不指定</option>
              {(countryOptions.data ?? []).map((opt) => (
                <option key={opt.code} value={opt.code}>
                  {opt.code} - {opt.label}
                </option>
              ))}
            </select>
          </div>
          {isEdit && (
            <div className="space-y-1">
              <Label htmlFor="shop-status">状态</Label>
              <select
                id="shop-status"
                className="h-9 w-full rounded-md border bg-background px-3 text-sm"
                value={status}
                onChange={(e) => setStatus(Number(e.target.value))}
              >
                <option value={1}>启用</option>
                <option value={0}>停用</option>
              </select>
            </div>
          )}
          <ShopSecretConfigEditor
            salesPlatform={salesPlatform}
            value={secretState}
            onChange={setSecretState}
            existingSecret={initial?.secretConfig.secret}
            idPrefix="shop-form-secret"
          />
          {error && <p className="text-sm text-destructive">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中..." : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
