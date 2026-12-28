import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { B2Badge } from "@/features/common/b2"
import {
  PLATFORM_SECRET_TYPES,
  type PlatformSecret,
  PlatformSecretSchema,
  type SecretType,
  SecretTypeLabels,
  type ShopSecretConfig,
} from "@/lib/schemas/base"
import type { SalesPlatformSchema } from "@/lib/schemas/common"
import { EyeIcon, EyeOffIcon } from "lucide-react"
import { useState } from "react"
import type { z } from "zod"

type SalesPlatform = z.infer<typeof SalesPlatformSchema>

export type SecretEditorState = {
  authorized: boolean
  secretType: SecretType | ""
  mode: "form" | "json"
  jsonText: string
  // Medusa
  medusaSecretApiKey: string
  medusaBaseUrl: string
  // Amazon
  amazonClientId: string
  amazonClientSecret: string
  amazonRefreshToken: string
  amazonSellerId: string
  amazonMarketplaceId: string
  // Shopify
  shopifyAccessToken: string
  shopifyApiSecretKey: string
  shopifyStoreDomain: string
  // eBay
  ebayAppId: string
  ebayCertId: string
  ebayDevId: string
  ebayRefreshToken: string
  // Walmart
  walmartClientId: string
  walmartClientSecret: string
}

const AUTH_STATUS_LABELS: Record<string, string> = {
  ON: "已授权",
  OFF: "未授权",
}

export function createEmptySecretEditorState(
  salesPlatform: SalesPlatform,
  initial?: ShopSecretConfig | null,
): SecretEditorState {
  const allowed = PLATFORM_SECRET_TYPES[salesPlatform] ?? []
  const secret = initial?.secret ?? null
  const secretType: SecretType | "" = secret && allowed.includes(secret.type) ? secret.type : ""

  const base: SecretEditorState = {
    authorized: initial?.authorized ?? false,
    secretType,
    mode: "form",
    jsonText: secret && secretType ? JSON.stringify(secret, null, 2) : "",
    medusaSecretApiKey: "",
    medusaBaseUrl: "",
    amazonClientId: "",
    amazonClientSecret: "",
    amazonRefreshToken: "",
    amazonSellerId: "",
    amazonMarketplaceId: "",
    shopifyAccessToken: "",
    shopifyApiSecretKey: "",
    shopifyStoreDomain: "",
    ebayAppId: "",
    ebayCertId: "",
    ebayDevId: "",
    ebayRefreshToken: "",
    walmartClientId: "",
    walmartClientSecret: "",
  }

  if (!secret || !secretType) return base
  return applySecretToState(base, secret)
}

function applySecretToState(state: SecretEditorState, secret: PlatformSecret): SecretEditorState {
  const next: SecretEditorState = {
    ...state,
    secretType: secret.type,
    jsonText: JSON.stringify(secret, null, 2),
  }
  switch (secret.type) {
    case "MEDUSA":
      return {
        ...next,
        medusaSecretApiKey: secret.secretApiKey,
        medusaBaseUrl: secret.baseUrl ?? "",
      }
    case "AMAZON":
      return {
        ...next,
        amazonClientId: secret.clientId,
        amazonClientSecret: secret.clientSecret,
        amazonRefreshToken: secret.refreshToken,
        amazonSellerId: secret.sellerId ?? "",
        amazonMarketplaceId: secret.marketplaceId ?? "",
      }
    case "SHOPIFY":
      return {
        ...next,
        shopifyAccessToken: secret.accessToken,
        shopifyApiSecretKey: secret.apiSecretKey,
        shopifyStoreDomain: secret.storeDomain ?? "",
      }
    case "EBAY":
      return {
        ...next,
        ebayAppId: secret.appId,
        ebayCertId: secret.certId,
        ebayDevId: secret.devId ?? "",
        ebayRefreshToken: secret.refreshToken,
      }
    case "WALMART":
      return {
        ...next,
        walmartClientId: secret.clientId,
        walmartClientSecret: secret.clientSecret,
      }
  }
}

export function buildSecretFromForm(state: SecretEditorState): PlatformSecret | null {
  switch (state.secretType) {
    case "":
      return null
    case "MEDUSA":
      return {
        type: "MEDUSA",
        secretApiKey: state.medusaSecretApiKey.trim(),
        baseUrl: state.medusaBaseUrl.trim() || null,
      }
    case "AMAZON":
      return {
        type: "AMAZON",
        clientId: state.amazonClientId.trim(),
        clientSecret: state.amazonClientSecret.trim(),
        refreshToken: state.amazonRefreshToken.trim(),
        sellerId: state.amazonSellerId.trim() || null,
        marketplaceId: state.amazonMarketplaceId.trim() || null,
      }
    case "SHOPIFY":
      return {
        type: "SHOPIFY",
        accessToken: state.shopifyAccessToken.trim(),
        apiSecretKey: state.shopifyApiSecretKey.trim(),
        storeDomain: state.shopifyStoreDomain.trim() || null,
      }
    case "EBAY":
      return {
        type: "EBAY",
        appId: state.ebayAppId.trim(),
        certId: state.ebayCertId.trim(),
        devId: state.ebayDevId.trim() || null,
        refreshToken: state.ebayRefreshToken.trim(),
      }
    case "WALMART":
      return {
        type: "WALMART",
        clientId: state.walmartClientId.trim(),
        clientSecret: state.walmartClientSecret.trim(),
      }
  }
}

export function parseSecretJsonInput(
  rawJson: string,
  fallbackType: SecretType | "",
): { ok: true; secret: PlatformSecret | null } | { ok: false; error: string } {
  const trimmed = rawJson.trim()
  if (!trimmed) {
    return { ok: true, secret: null }
  }
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    return { ok: false, error: "JSON 格式无效，请检查括号、引号与逗号" }
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    return { ok: false, error: "Secret 必须是 JSON 对象" }
  }
  const obj = parsed as Record<string, unknown>
  const withType = obj.type === undefined && fallbackType ? { type: fallbackType, ...obj } : obj
  const result = PlatformSecretSchema.safeParse(withType)
  if (!result.success) {
    const issue = result.error.issues[0]
    const path = issue?.path?.length ? `${issue.path.join(".")}: ` : ""
    return { ok: false, error: `Secret 字段校验失败（${path}${issue?.message ?? "结构不匹配"}）` }
  }
  return { ok: true, secret: result.data }
}

export function buildSecretConfigPayload(
  state: SecretEditorState,
  salesPlatform: SalesPlatform,
): { ok: true; config: ShopSecretConfig } | { ok: false; error: string } {
  const allowed = PLATFORM_SECRET_TYPES[salesPlatform] ?? []
  let secret: PlatformSecret | null = null

  if (state.mode === "json") {
    const parsed = parseSecretJsonInput(state.jsonText, state.secretType)
    if (!parsed.ok) return parsed
    secret = parsed.secret
  } else {
    secret = buildSecretFromForm(state)
  }

  if (secret && !allowed.includes(secret.type)) {
    return {
      ok: false,
      error: `凭证类型 ${SecretTypeLabels[secret.type]} 与当前销售平台不匹配`,
    }
  }
  if (state.authorized && !secret) {
    return {
      ok: false,
      error: "开启授权开关前请先选择凭证类型并填写凭证信息",
    }
  }
  return {
    ok: true,
    config: {
      authorized: state.authorized,
      secret,
    },
  }
}

export function resetStateForPlatform(
  prev: SecretEditorState,
  salesPlatform: SalesPlatform,
): SecretEditorState {
  const allowed = PLATFORM_SECRET_TYPES[salesPlatform] ?? []
  if (prev.secretType && allowed.includes(prev.secretType)) {
    return prev
  }
  return {
    ...createEmptySecretEditorState(salesPlatform),
    authorized: prev.authorized && allowed.length > 0 ? prev.authorized : false,
    secretType: prev.authorized && allowed.length === 1 ? (allowed[0] ?? "") : "",
  }
}

function getMaskedHint(
  existingSecret: PlatformSecret | null | undefined,
  expectedType: SecretType,
  field: string,
): string | null {
  if (!existingSecret || existingSecret.type !== expectedType) return null
  const record = existingSecret as unknown as Record<string, unknown>
  const val = record[field]
  return typeof val === "string" && val.trim().length > 0 ? val.trim() : null
}

function SecretPasswordInput({
  id,
  value,
  onChange,
  placeholder,
  maskedHint,
}: {
  id: string
  value: string
  onChange: (value: string) => void
  placeholder?: string
  maskedHint?: string | null
}) {
  const [visible, setVisible] = useState(false)
  return (
    <div className="space-y-1">
      <div className="relative">
        <Input
          id={id}
          type={visible ? "text" : "password"}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder={maskedHint ? `已配置（${maskedHint}），留空保持不变` : placeholder}
          className="pr-9 font-mono text-xs"
        />
        <Button
          type="button"
          variant="ghost"
          size="sm"
          aria-label={visible ? "隐藏密钥" : "显示密钥"}
          className="absolute top-0 right-0 h-9 w-9 px-0"
          onClick={() => setVisible((v) => !v)}
        >
          {visible ? <EyeOffIcon className="size-4" /> : <EyeIcon className="size-4" />}
        </Button>
      </div>
      {maskedHint && (
        <p className="text-[11px] text-muted-foreground">
          当前已保存：<span className="font-mono">{maskedHint}</span>
          （留空或保持脱敏值不会覆盖原密钥）
        </p>
      )}
    </div>
  )
}

export function ShopSecretConfigEditor({
  salesPlatform,
  value,
  onChange,
  existingSecret,
  idPrefix = "secret",
}: {
  salesPlatform: SalesPlatform
  value: SecretEditorState
  onChange: (next: SecretEditorState) => void
  existingSecret?: PlatformSecret | null
  idPrefix?: string
}) {
  const allowedTypes = PLATFORM_SECRET_TYPES[salesPlatform] ?? []
  const [jsonError, setJsonError] = useState<string | null>(null)

  function handleAuthorizedChange(checked: boolean) {
    let nextType = value.secretType
    if (checked && !nextType && allowedTypes.length === 1) {
      nextType = allowedTypes[0] ?? ""
    }
    const nextState: SecretEditorState = {
      ...value,
      authorized: checked,
      secretType: nextType,
    }
    if (nextState.mode === "json" && !nextState.jsonText.trim() && nextType) {
      const template = buildSecretFromForm(nextState)
      nextState.jsonText = template ? JSON.stringify(template, null, 2) : ""
    }
    onChange(nextState)
  }

  function handleTypeChange(nextType: SecretType | "") {
    setJsonError(null)
    const next: SecretEditorState = {
      ...value,
      secretType: nextType,
    }
    if (next.mode === "json") {
      const template = buildSecretFromForm(next)
      next.jsonText = template ? JSON.stringify(template, null, 2) : ""
    }
    onChange(next)
  }

  function switchMode(nextMode: "form" | "json") {
    if (nextMode === value.mode) return
    setJsonError(null)
    if (nextMode === "json") {
      const secret = buildSecretFromForm(value)
      onChange({
        ...value,
        mode: "json",
        jsonText: secret ? JSON.stringify(secret, null, 2) : "",
      })
    } else {
      const parsed = parseSecretJsonInput(value.jsonText, value.secretType)
      if (!parsed.ok) {
        setJsonError(parsed.error)
        return
      }
      if (!parsed.secret) {
        onChange({ ...value, mode: "form", secretType: "" })
      } else {
        if (!allowedTypes.includes(parsed.secret.type)) {
          setJsonError(`凭证类型 ${SecretTypeLabels[parsed.secret.type]} 与当前销售平台不匹配`)
          return
        }
        onChange({ ...applySecretToState(value, parsed.secret), mode: "form" })
      }
    }
  }

  const jsonPlaceholder =
    value.secretType === "MEDUSA"
      ? '{\n  "type": "MEDUSA",\n  "secretApiKey": "sk_..."\n}'
      : '{\n  "type": "AMAZON",\n  "clientId": "...",\n  "clientSecret": "...",\n  "refreshToken": "..."\n}'

  return (
    <div className="space-y-3 rounded-lg border bg-muted/20 p-3">
      <div className="flex items-start justify-between gap-3">
        <div className="flex items-start gap-2">
          <Checkbox
            id={`${idPrefix}-authorized`}
            checked={value.authorized}
            onCheckedChange={(checked) => handleAuthorizedChange(checked === true)}
            className="mt-0.5"
          />
          <div className="space-y-0.5">
            <Label htmlFor={`${idPrefix}-authorized`} className="cursor-pointer font-medium">
              授权开关（SecretConfig）
            </Label>
            <p className="text-xs text-muted-foreground">
              保存后通过 Kafka 实时同步至渠道同步服务；关闭授权将立即停止拉单与回写
            </p>
          </div>
        </div>
        <B2Badge status={value.authorized ? "ON" : "OFF"} labels={AUTH_STATUS_LABELS} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-3">
        <div className="flex items-center gap-2">
          <Label htmlFor={`${idPrefix}-type`} className="text-xs text-muted-foreground">
            凭证类型
          </Label>
          <select
            id={`${idPrefix}-type`}
            className="h-8 rounded-md border bg-background px-2.5 text-xs"
            value={value.secretType}
            onChange={(e) => handleTypeChange(e.target.value as SecretType | "")}
          >
            <option value="">未配置</option>
            {allowedTypes.map((t) => (
              <option key={t} value={t}>
                {SecretTypeLabels[t]}
              </option>
            ))}
          </select>
        </div>

        <div className="inline-flex rounded-md border bg-background p-0.5">
          <button
            type="button"
            className={`rounded px-2.5 py-1 text-xs transition-colors ${
              value.mode === "form"
                ? "bg-primary text-primary-foreground"
                : "text-muted-foreground hover:text-foreground"
            }`}
            onClick={() => switchMode("form")}
          >
            表单模式
          </button>
          <button
            type="button"
            className={`rounded px-2.5 py-1 text-xs transition-colors ${
              value.mode === "json"
                ? "bg-primary text-primary-foreground"
                : "text-muted-foreground hover:text-foreground"
            }`}
            onClick={() => switchMode("json")}
          >
            JSON 模式
          </button>
        </div>
      </div>

      {value.mode === "json" ? (
        <div className="space-y-1.5">
          <Label htmlFor={`${idPrefix}-json`} className="text-xs">
            Secret JSON（多态对象，省略 type 时按当前凭证类型补全）
          </Label>
          <textarea
            id={`${idPrefix}-json`}
            rows={6}
            value={value.jsonText}
            onChange={(e) => {
              const nextText = e.target.value
              onChange({ ...value, jsonText: nextText })
              const check = parseSecretJsonInput(nextText, value.secretType)
              setJsonError(check.ok ? null : check.error)
            }}
            placeholder={jsonPlaceholder}
            className="w-full rounded-md border bg-background px-3 py-2 font-mono text-xs focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
          />
          {jsonError && <p className="text-xs text-destructive">{jsonError}</p>}
        </div>
      ) : value.secretType === "" ? (
        <p className="text-xs text-muted-foreground">
          暂未选择凭证类型。如需启用渠道自动同步，请打开授权开关并选择对应凭证类型。
        </p>
      ) : value.secretType === "MEDUSA" ? (
        <div className="space-y-2.5">
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-medusa-key`} className="text-xs">
              Secret API Key *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-medusa-key`}
              value={value.medusaSecretApiKey}
              onChange={(v) => onChange({ ...value, medusaSecretApiKey: v })}
              placeholder="sk_..."
              maskedHint={getMaskedHint(existingSecret, "MEDUSA", "secretApiKey")}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-medusa-url`} className="text-xs">
              Medusa Admin URL（可选，留空使用同步服务默认地址）
            </Label>
            <Input
              id={`${idPrefix}-medusa-url`}
              value={value.medusaBaseUrl}
              onChange={(e) => onChange({ ...value, medusaBaseUrl: e.target.value })}
              placeholder="如 http://host.docker.internal:9000"
              className="font-mono text-xs"
            />
          </div>
        </div>
      ) : value.secretType === "AMAZON" ? (
        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <div className="space-y-1 sm:col-span-2">
            <Label htmlFor={`${idPrefix}-amz-cid`} className="text-xs">
              Client ID *
            </Label>
            <Input
              id={`${idPrefix}-amz-cid`}
              value={value.amazonClientId}
              onChange={(e) => onChange({ ...value, amazonClientId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
          <div className="space-y-1 sm:col-span-2">
            <Label htmlFor={`${idPrefix}-amz-secret`} className="text-xs">
              Client Secret *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-amz-secret`}
              value={value.amazonClientSecret}
              onChange={(v) => onChange({ ...value, amazonClientSecret: v })}
              maskedHint={getMaskedHint(existingSecret, "AMAZON", "clientSecret")}
            />
          </div>
          <div className="space-y-1 sm:col-span-2">
            <Label htmlFor={`${idPrefix}-amz-refresh`} className="text-xs">
              Refresh Token *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-amz-refresh`}
              value={value.amazonRefreshToken}
              onChange={(v) => onChange({ ...value, amazonRefreshToken: v })}
              maskedHint={getMaskedHint(existingSecret, "AMAZON", "refreshToken")}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-amz-seller`} className="text-xs">
              Seller ID（可选）
            </Label>
            <Input
              id={`${idPrefix}-amz-seller`}
              value={value.amazonSellerId}
              onChange={(e) => onChange({ ...value, amazonSellerId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-amz-mp`} className="text-xs">
              Marketplace ID（可选）
            </Label>
            <Input
              id={`${idPrefix}-amz-mp`}
              value={value.amazonMarketplaceId}
              onChange={(e) => onChange({ ...value, amazonMarketplaceId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
        </div>
      ) : value.secretType === "SHOPIFY" ? (
        <div className="space-y-2.5">
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-shopify-token`} className="text-xs">
              Access Token *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-shopify-token`}
              value={value.shopifyAccessToken}
              onChange={(v) => onChange({ ...value, shopifyAccessToken: v })}
              placeholder="shpat_..."
              maskedHint={getMaskedHint(existingSecret, "SHOPIFY", "accessToken")}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-shopify-secret`} className="text-xs">
              API Secret Key *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-shopify-secret`}
              value={value.shopifyApiSecretKey}
              onChange={(v) => onChange({ ...value, shopifyApiSecretKey: v })}
              maskedHint={getMaskedHint(existingSecret, "SHOPIFY", "apiSecretKey")}
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-shopify-domain`} className="text-xs">
              Store Domain（可选）
            </Label>
            <Input
              id={`${idPrefix}-shopify-domain`}
              value={value.shopifyStoreDomain}
              onChange={(e) => onChange({ ...value, shopifyStoreDomain: e.target.value })}
              placeholder="example.myshopify.com"
              className="font-mono text-xs"
            />
          </div>
        </div>
      ) : value.secretType === "EBAY" ? (
        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-ebay-app`} className="text-xs">
              App ID *
            </Label>
            <Input
              id={`${idPrefix}-ebay-app`}
              value={value.ebayAppId}
              onChange={(e) => onChange({ ...value, ebayAppId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-ebay-dev`} className="text-xs">
              Dev ID（可选）
            </Label>
            <Input
              id={`${idPrefix}-ebay-dev`}
              value={value.ebayDevId}
              onChange={(e) => onChange({ ...value, ebayDevId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
          <div className="space-y-1 sm:col-span-2">
            <Label htmlFor={`${idPrefix}-ebay-cert`} className="text-xs">
              Cert ID *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-ebay-cert`}
              value={value.ebayCertId}
              onChange={(v) => onChange({ ...value, ebayCertId: v })}
              maskedHint={getMaskedHint(existingSecret, "EBAY", "certId")}
            />
          </div>
          <div className="space-y-1 sm:col-span-2">
            <Label htmlFor={`${idPrefix}-ebay-refresh`} className="text-xs">
              Refresh Token *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-ebay-refresh`}
              value={value.ebayRefreshToken}
              onChange={(v) => onChange({ ...value, ebayRefreshToken: v })}
              maskedHint={getMaskedHint(existingSecret, "EBAY", "refreshToken")}
            />
          </div>
        </div>
      ) : (
        <div className="space-y-2.5">
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-wm-cid`} className="text-xs">
              Client ID *
            </Label>
            <Input
              id={`${idPrefix}-wm-cid`}
              value={value.walmartClientId}
              onChange={(e) => onChange({ ...value, walmartClientId: e.target.value })}
              className="font-mono text-xs"
            />
          </div>
          <div className="space-y-1">
            <Label htmlFor={`${idPrefix}-wm-secret`} className="text-xs">
              Client Secret *
            </Label>
            <SecretPasswordInput
              id={`${idPrefix}-wm-secret`}
              value={value.walmartClientSecret}
              onChange={(v) => onChange({ ...value, walmartClientSecret: v })}
              maskedHint={getMaskedHint(existingSecret, "WALMART", "clientSecret")}
            />
          </div>
        </div>
      )}
    </div>
  )
}
