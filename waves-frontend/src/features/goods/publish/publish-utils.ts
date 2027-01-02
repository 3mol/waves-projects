import type {
  PrecheckChannelSnapshot,
  PublishChannelConfigDto,
  PublishOptionDto,
  PublishValidationIssue,
  PublishVariantDto,
  SaveSpuListingRequest,
} from "@/lib/schemas/spu-publish"
import type { PublishMetadataResponse } from "@/lib/schemas/sync"

export const HANDLE_REGEX = /^[a-z0-9]+(?:-[a-z0-9]+)*$/
export const HTTP_URL_REGEX = /^https?:\/\/.+/i
export const DEFAULT_REGION_CURRENCIES = ["USD", "EUR"] as const
export const DEFAULT_MARKUP_MULTIPLIER = 2.5
export const DEFAULT_COST_CURRENCY = "CNY"
export const COST_CURRENCY_OPTIONS = ["CNY", "USD", "EUR", "GBP", "JPY", "CAD", "AUD"] as const

export function resolvePublishImageUrl(url: string, origin?: string): string {
  const trimmed = url.trim()
  if (!trimmed) return ""
  if (HTTP_URL_REGEX.test(trimmed)) return trimmed
  if (trimmed.startsWith("/") && !trimmed.startsWith("//") && !/\s/.test(trimmed)) {
    const base =
      origin?.trim().replace(/\/+$/, "") ||
      (typeof window !== "undefined" ? window.location.origin.replace(/\/+$/, "") : "")
    return base ? `${base}${trimmed}` : trimmed
  }
  return trimmed
}

export function generateSlugHandle(shopCode: string, spuCode: string): string {
  const raw = `waves-${shopCode}-${spuCode}`.toLowerCase()
  const normalized = raw
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/-+/g, "-")
    .replace(/^-+|-+$/g, "")
  return normalized || "waves-product"
}

export function getRegionCurrencies(
  metadata: PublishMetadataResponse | null | undefined,
): string[] {
  const fromMeta = (metadata?.supportedCurrencies ?? [])
    .map((c) => c.trim().toUpperCase())
    .filter((c) => c.length > 0)
  if (fromMeta.length > 0) {
    return Array.from(new Set(fromMeta))
  }
  return [...DEFAULT_REGION_CURRENCIES]
}

export function buildChannelSnapshot(
  metadata: PublishMetadataResponse | null | undefined,
  sellableStockBySku: Record<string, number>,
): PrecheckChannelSnapshot {
  const enabledSalesChannelIds = (metadata?.salesChannels ?? [])
    .filter((c) => !c.disabled)
    .map((c) => c.id)
  const validShippingProfileIds = (metadata?.shippingProfiles ?? []).map((p) => p.id)
  const regionCurrencyCodes = getRegionCurrencies(metadata)

  return {
    reachable: metadata?.reachable ?? false,
    adapterEnabled: metadata?.adapterEnabled ?? false,
    enabledSalesChannelIds,
    validShippingProfileIds,
    regionCurrencyCodes,
    sellableStockBySku,
  }
}

export function applyDefaultChannelConfig(
  config: PublishChannelConfigDto,
  metadata: PublishMetadataResponse | null | undefined,
): { config: PublishChannelConfigDto; changed: boolean } {
  if (!metadata || !metadata.reachable) {
    return { config, changed: false }
  }
  let changed = false
  let salesChannelIds = config.salesChannelIds
  let shippingProfileId = config.shippingProfileId

  if (salesChannelIds.length === 0) {
    const firstEnabled = metadata.salesChannels.find((c) => !c.disabled)
    if (firstEnabled) {
      salesChannelIds = [firstEnabled.id]
      changed = true
    }
  }

  if (!shippingProfileId?.trim()) {
    const defaultProfile =
      metadata.shippingProfiles.find((p) => p.type?.toLowerCase() === "default") ??
      metadata.shippingProfiles[0]
    if (defaultProfile) {
      shippingProfileId = defaultProfile.id
      changed = true
    }
  }

  return changed
    ? { config: { ...config, salesChannelIds, shippingProfileId }, changed }
    : { config, changed: false }
}

export function applyBatchFillPrices(
  variants: PublishVariantDto[],
  basePriceBySku: Record<string, number>,
  currencyCode: string,
  rate = 1,
): PublishVariantDto[] {
  const normCurrency = currencyCode.trim().toLowerCase()
  return variants.map((v) => {
    if (!v.selected) return v
    const base = basePriceBySku[v.skuCode]
    if (base == null || Number.isNaN(base) || base < 0) return v
    const nextAmount = Number((base * rate).toFixed(2))
    const exists = v.prices.some((p) => p.currencyCode.trim().toLowerCase() === normCurrency)
    const nextPrices = exists
      ? v.prices.map((p) =>
          p.currencyCode.trim().toLowerCase() === normCurrency ? { ...p, amount: nextAmount } : p,
        )
      : [...v.prices, { currencyCode: normCurrency, amount: nextAmount }]
    return { ...v, prices: nextPrices }
  })
}

export function applyMarkupPricing(
  variants: PublishVariantDto[],
  basePriceBySku: Record<string, number>,
  rateByCurrency: Record<string, number>,
  multiplier: number,
): PublishVariantDto[] {
  if (!Number.isFinite(multiplier) || multiplier <= 0) {
    return variants
  }
  let nextVariants = variants
  for (const [currency, rate] of Object.entries(rateByCurrency)) {
    if (!Number.isFinite(rate) || rate <= 0) continue
    nextVariants = applyBatchFillPrices(nextVariants, basePriceBySku, currency, rate * multiplier)
  }
  return nextVariants
}

export function getVariantPrice(variant: PublishVariantDto, currencyCode: string): string {
  const target = currencyCode.trim().toLowerCase()
  const hit = variant.prices.find((p) => p.currencyCode.trim().toLowerCase() === target)
  if (!hit || hit.amount === "" || hit.amount == null) return ""
  return String(hit.amount)
}

export function setVariantPrice(
  variant: PublishVariantDto,
  currencyCode: string,
  rawValue: string,
): PublishVariantDto {
  const target = currencyCode.trim().toLowerCase()
  const trimmed = rawValue.trim()
  const filtered = variant.prices.filter((p) => p.currencyCode.trim().toLowerCase() !== target)
  if (!trimmed) {
    return { ...variant, prices: filtered }
  }
  const parsed = Number(trimmed)
  const amount = Number.isNaN(parsed) ? trimmed : parsed
  return { ...variant, prices: [...filtered, { currencyCode: target, amount }] }
}

export function deriveOptionSummary(options: PublishOptionDto[]): PublishOptionDto[] {
  return options
    .map((opt) => ({
      title: opt.title.trim(),
      values: Array.from(new Set(opt.values.map((v) => v.trim()).filter((v) => v.length > 0))),
    }))
    .filter((opt) => opt.title.length > 0 && opt.values.length > 0)
}

export interface AddableSpuSku {
  skuCode: string
  name: string
  price: number | string
  status?: number
  attributes?: { code: string; name: string; value: string }[]
}

function splitOptionTokens(raw: string): string[] {
  return raw
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
}

function findOptionValueCaseInsensitive(
  optionsMap: Record<string, string>,
  targetTitle: string,
): string {
  if (Object.prototype.hasOwnProperty.call(optionsMap, targetTitle)) {
    return optionsMap[targetTitle]?.trim() ?? ""
  }
  const lower = targetTitle.trim().toLowerCase()
  for (const [k, v] of Object.entries(optionsMap)) {
    if (k.trim().toLowerCase() === lower) {
      return v?.trim() ?? ""
    }
  }
  return ""
}

export function syncOptionsWithVariants(
  options: PublishOptionDto[],
  variants: PublishVariantDto[],
): PublishOptionDto[] {
  return options.map((opt) => {
    const title = opt.title.trim()
    const values = new Set(opt.values.map((v) => v.trim()).filter((v) => v.length > 0))
    if (title) {
      for (const variant of variants) {
        const val = findOptionValueCaseInsensitive(variant.options, title)
        if (val) values.add(val)
      }
    }
    return { title: opt.title, values: Array.from(values) }
  })
}

export function deriveVariantTitle(
  options: PublishOptionDto[],
  variantOptions: Record<string, string>,
  fallback: string,
): string {
  const parts: string[] = []
  let isDefaultOnly = true
  for (const opt of options) {
    const title = opt.title.trim()
    if (!title) continue
    const val = findOptionValueCaseInsensitive(variantOptions, title)
    if (!val) continue
    parts.push(val)
    if (title !== "Default" || val !== "Default") {
      isDefaultOnly = false
    }
  }
  if (parts.length > 0 && !isDefaultOnly) {
    return parts.join(" / ")
  }
  return fallback
}

export function addOptionDimension(
  draft: SaveSpuListingRequest,
  rawTitle: string,
  initialValues: string[] = [],
  valueBySku: Record<string, string> = {},
): SaveSpuListingRequest {
  const title = rawTitle.trim()
  if (!title) return draft
  const lower = title.toLowerCase()
  if (draft.options.some((opt) => opt.title.trim().toLowerCase() === lower)) {
    return draft
  }

  const nextValues = new Set(initialValues.map((v) => v.trim()).filter((v) => v.length > 0))
  const nextOptionList: PublishOptionDto[] = [...draft.options, { title, values: [] }]
  const nextVariants = draft.variants.map((variant) => {
    const mapped = valueBySku[variant.skuCode]?.trim() ?? ""
    if (!mapped) {
      return {
        ...variant,
        variantTitle: deriveVariantTitle(nextOptionList, variant.options, variant.skuCode),
      }
    }
    nextValues.add(mapped)
    const nextOptMap = { ...variant.options, [title]: mapped }
    return {
      ...variant,
      options: nextOptMap,
      variantTitle: deriveVariantTitle(nextOptionList, nextOptMap, variant.skuCode),
    }
  })

  const nextOptions = [...draft.options, { title, values: Array.from(nextValues) }]
  return {
    ...draft,
    options: syncOptionsWithVariants(nextOptions, nextVariants),
    variants: nextVariants,
  }
}

export function renameOptionDimension(
  draft: SaveSpuListingRequest,
  oldTitle: string,
  rawNewTitle: string,
): SaveSpuListingRequest {
  const prevTitle = oldTitle.trim()
  const newTitle = rawNewTitle.trim()
  if (!prevTitle || !newTitle || prevTitle === newTitle) return draft
  const prevLower = prevTitle.toLowerCase()
  const newLower = newTitle.toLowerCase()

  const conflict = draft.options.some(
    (opt) =>
      opt.title.trim().toLowerCase() === newLower && opt.title.trim().toLowerCase() !== prevLower,
  )
  if (conflict) return draft

  const nextOptions = draft.options.map((opt) =>
    opt.title.trim().toLowerCase() === prevLower ? { ...opt, title: newTitle } : opt,
  )
  const nextVariants = draft.variants.map((variant) => {
    const nextOptMap: Record<string, string> = {}
    for (const [k, v] of Object.entries(variant.options)) {
      if (k.trim().toLowerCase() === prevLower) {
        nextOptMap[newTitle] = v
      } else {
        nextOptMap[k] = v
      }
    }
    return {
      ...variant,
      options: nextOptMap,
      variantTitle: deriveVariantTitle(nextOptions, nextOptMap, variant.skuCode),
    }
  })
  return {
    ...draft,
    options: syncOptionsWithVariants(nextOptions, nextVariants),
    variants: nextVariants,
  }
}

export function removeOptionDimension(
  draft: SaveSpuListingRequest,
  title: string,
): SaveSpuListingRequest {
  const targetLower = title.trim().toLowerCase()
  if (!targetLower) return draft
  const nextOptions = draft.options.filter((opt) => opt.title.trim().toLowerCase() !== targetLower)
  if (nextOptions.length === draft.options.length) return draft
  const nextVariants = draft.variants.map((variant) => {
    const nextOptMap: Record<string, string> = {}
    for (const [k, v] of Object.entries(variant.options)) {
      if (k.trim().toLowerCase() !== targetLower) {
        nextOptMap[k] = v
      }
    }
    return {
      ...variant,
      options: nextOptMap,
      variantTitle: deriveVariantTitle(nextOptions, nextOptMap, variant.skuCode),
    }
  })
  return {
    ...draft,
    options: nextOptions,
    variants: nextVariants,
  }
}

export function addOptionValue(
  draft: SaveSpuListingRequest,
  optionTitle: string,
  rawInput: string,
): SaveSpuListingRequest {
  const tokens = splitOptionTokens(rawInput)
  if (tokens.length === 0) return draft
  const targetLower = optionTitle.trim().toLowerCase()
  const nextOptions = draft.options.map((opt) => {
    if (opt.title.trim().toLowerCase() !== targetLower) return opt
    const merged = new Set(opt.values.map((v) => v.trim()).filter((v) => v.length > 0))
    for (const token of tokens) {
      merged.add(token)
    }
    return { ...opt, values: Array.from(merged) }
  })
  return { ...draft, options: nextOptions }
}

export function removeOptionValue(
  draft: SaveSpuListingRequest,
  optionTitle: string,
  value: string,
): SaveSpuListingRequest {
  const targetLower = optionTitle.trim().toLowerCase()
  const valueTrimmed = value.trim()
  const nextOptions = draft.options.map((opt) => {
    if (opt.title.trim().toLowerCase() !== targetLower) return opt
    return { ...opt, values: opt.values.filter((v) => v.trim() !== valueTrimmed) }
  })
  const nextVariants = draft.variants.map((variant) => {
    let changed = false
    const nextOptMap = { ...variant.options }
    for (const [k, v] of Object.entries(nextOptMap)) {
      if (k.trim().toLowerCase() === targetLower && v.trim() === valueTrimmed) {
        delete nextOptMap[k]
        changed = true
      }
    }
    if (!changed) return variant
    return {
      ...variant,
      options: nextOptMap,
      variantTitle: deriveVariantTitle(nextOptions, nextOptMap, variant.skuCode),
    }
  })
  return {
    ...draft,
    options: nextOptions,
    variants: nextVariants,
  }
}

export function setVariantOptionValue(
  draft: SaveSpuListingRequest,
  skuCode: string,
  optionTitle: string,
  rawValue: string,
): SaveSpuListingRequest {
  const canonicalTitle =
    draft.options.find((opt) => opt.title.trim().toLowerCase() === optionTitle.trim().toLowerCase())
      ?.title ?? optionTitle.trim()
  const trimmedVal = rawValue.trim()
  const nextVariants = draft.variants.map((variant) => {
    if (variant.skuCode !== skuCode) return variant
    const nextOptMap: Record<string, string> = {}
    for (const [k, v] of Object.entries(variant.options)) {
      if (k.trim().toLowerCase() !== canonicalTitle.trim().toLowerCase()) {
        nextOptMap[k] = v
      }
    }
    if (trimmedVal) {
      nextOptMap[canonicalTitle] = trimmedVal
    }
    return {
      ...variant,
      options: nextOptMap,
      variantTitle: deriveVariantTitle(draft.options, nextOptMap, variant.skuCode),
    }
  })
  return {
    ...draft,
    options: syncOptionsWithVariants(draft.options, nextVariants),
    variants: nextVariants,
  }
}

export function removeVariantFromDraft(
  draft: SaveSpuListingRequest,
  skuCode: string,
): SaveSpuListingRequest {
  const nextVariants = draft.variants.filter((v) => v.skuCode !== skuCode)
  if (nextVariants.length === draft.variants.length) return draft
  return { ...draft, variants: nextVariants }
}

function matchSkuAttributeValue(sku: AddableSpuSku, optionTitle: string): string {
  const target = optionTitle.trim().toLowerCase()
  const hit = (sku.attributes ?? []).find(
    (attr) =>
      attr.name.trim().toLowerCase() === target || attr.code.trim().toLowerCase() === target,
  )
  return hit?.value.trim() ?? ""
}

export function addVariantToDraft(
  draft: SaveSpuListingRequest,
  sku: AddableSpuSku,
  cachedVariant: PublishVariantDto | undefined,
  defaultCurrency: string,
): SaveSpuListingRequest {
  if (draft.variants.some((v) => v.skuCode === sku.skuCode)) {
    return draft
  }

  const alignedOptions: Record<string, string> = {}
  const isSingleDefault = draft.options.length === 1 && draft.options[0].title.trim() === "Default"

  for (const opt of draft.options) {
    const title = opt.title.trim()
    if (!title) continue
    const fromCache = cachedVariant
      ? findOptionValueCaseInsensitive(cachedVariant.options, title)
      : ""
    const fromAttr = fromCache || matchSkuAttributeValue(sku, title)
    const fallback = fromAttr || (isSingleDefault ? "Default" : "")
    if (fallback) {
      alignedOptions[opt.title] = fallback
    }
  }

  const fallbackTitle = sku.name.trim() || sku.skuCode
  const variantTitle = deriveVariantTitle(draft.options, alignedOptions, fallbackTitle)

  let nextVariant: PublishVariantDto
  if (cachedVariant) {
    nextVariant = {
      ...cachedVariant,
      skuCode: sku.skuCode,
      platformSku: cachedVariant.platformSku.trim() || sku.skuCode,
      selected: true,
      options: alignedOptions,
      variantTitle,
      prices: cachedVariant.prices.map((p) => ({ ...p })),
    }
  } else {
    const numericPrice = Number(sku.price)
    const normCurrency = defaultCurrency.trim().toLowerCase() || "usd"
    const prices =
      Number.isFinite(numericPrice) && numericPrice >= 0
        ? [{ currencyCode: normCurrency, amount: numericPrice }]
        : []
    nextVariant = {
      skuCode: sku.skuCode,
      platformSku: sku.skuCode,
      variantTitle,
      selected: true,
      options: alignedOptions,
      prices,
      allowBackorder: false,
      barcode: null,
      externalVariantId: null,
    }
  }

  const nextVariants = [...draft.variants, nextVariant]
  return {
    ...draft,
    options: syncOptionsWithVariants(draft.options, nextVariants),
    variants: nextVariants,
  }
}

export function computeLocalPrecheck(
  draft: SaveSpuListingRequest,
  shopCode: string,
  metadata: PublishMetadataResponse | null | undefined,
  sellableStockBySku: Record<string, number>,
): PublishValidationIssue[] {
  const issues: PublishValidationIssue[] = []
  const trimmedTitle = draft.title.trim()
  if (!trimmedTitle) {
    issues.push({
      code: "TITLE_REQUIRED",
      severity: "ERROR",
      scope: "SPU",
      fieldPath: "title",
      targetCode: null,
      title: "未填写商品标题",
      message: "请填写标题后再发布",
    })
  } else if (trimmedTitle.length > 200) {
    issues.push({
      code: "TITLE_TOO_LONG",
      severity: "ERROR",
      scope: "SPU",
      fieldPath: "title",
      targetCode: null,
      title: "商品标题过长",
      message: "最多支持 200 个字符",
    })
  }

  if (!HANDLE_REGEX.test(draft.handle.trim())) {
    issues.push({
      code: "HANDLE_INVALID",
      severity: "ERROR",
      scope: "SPU",
      fieldPath: "handle",
      targetCode: null,
      title: "链接标识格式无效",
      message: "仅支持小写字母、数字和 -",
    })
  }

  draft.imageUrls.forEach((url, idx) => {
    const resolved = resolvePublishImageUrl(url)
    if (!HTTP_URL_REGEX.test(resolved)) {
      issues.push({
        code: "IMAGE_URL_INVALID",
        severity: "ERROR",
        scope: "IMAGES",
        fieldPath: `imageUrls[${idx}]`,
        targetCode: null,
        title: `第 ${idx + 1} 张图片地址无效`,
        message: "需为 http(s):// 链接",
      })
    }
  })

  if (metadata && (!metadata.adapterEnabled || !metadata.reachable)) {
    issues.push({
      code: "CHANNEL_READY",
      severity: "ERROR",
      scope: "CHANNEL_CONFIG",
      fieldPath: "shopCode",
      targetCode: shopCode,
      title: metadata.adapterEnabled ? "无法连接目标店铺" : "店铺未启用刊登",
      message: metadata.errorMessage ?? "请检查目标店铺网络与密钥配置",
    })
  }

  const enabledChannelIds = new Set(
    (metadata?.salesChannels ?? []).filter((c) => !c.disabled).map((c) => c.id),
  )
  const hasValidChannel =
    draft.channelConfig.salesChannelIds.length > 0 &&
    (enabledChannelIds.size === 0 ||
      draft.channelConfig.salesChannelIds.every((id) => enabledChannelIds.has(id)))
  if (!hasValidChannel) {
    issues.push({
      code: "SALES_CHANNEL_REQUIRED",
      severity: "ERROR",
      scope: "CHANNEL_CONFIG",
      fieldPath: "channelConfig.salesChannelIds",
      targetCode: shopCode,
      title: "未选择销售渠道",
      message: "前台将无法展示此商品",
    })
  }

  const validProfileIds = new Set((metadata?.shippingProfiles ?? []).map((p) => p.id))
  const shippingProfileId = draft.channelConfig.shippingProfileId?.trim() ?? ""
  if (!shippingProfileId || (validProfileIds.size > 0 && !validProfileIds.has(shippingProfileId))) {
    issues.push({
      code: "SHIPPING_PROFILE_REQUIRED",
      severity: "ERROR",
      scope: "CHANNEL_CONFIG",
      fieldPath: "channelConfig.shippingProfileId",
      targetCode: shopCode,
      title: "未选择运费方案",
      message: "买家结账无法匹配物流",
    })
  }

  const selectedVariants = draft.variants.filter((v) => v.selected)
  if (selectedVariants.length === 0) {
    issues.push({
      code: "VARIANTS_EMPTY",
      severity: "ERROR",
      scope: "VARIANT",
      fieldPath: "variants",
      targetCode: null,
      title: "未勾选 SKU",
      message: "至少选择 1 个变体",
    })
    return issues
  }

  const regionCurrencies = getRegionCurrencies(metadata)
  const regionCurrencySet = new Set(regionCurrencies.map((c) => c.toLowerCase()))
  const currencyLabel = regionCurrencies.join(" 和 ")
  const rawOptionTitles = draft.options.map((o) => o.title.trim()).filter(Boolean)
  const seenOptTitles = new Set<string>()
  const optionTitles: string[] = []
  for (const title of rawOptionTitles) {
    const lower = title.toLowerCase()
    if (seenOptTitles.has(lower)) {
      issues.push({
        code: "OPTION_TITLE_DUPLICATE",
        severity: "ERROR",
        scope: "VARIANT",
        fieldPath: "options",
        targetCode: null,
        title: `属性名重复: ${title}`,
        message: "同一商品内属性名不可重复",
      })
    } else {
      seenOptTitles.add(lower)
      optionTitles.push(title)
    }
  }
  if (selectedVariants.length > 1 && optionTitles.length === 0) {
    issues.push({
      code: "OPTIONS_REQUIRED_FOR_MULTI_VARIANT",
      severity: "ERROR",
      scope: "VARIANT",
      fieldPath: "options",
      targetCode: null,
      title: "多变体商品需配置属性维度",
      message: "勾选多个 SKU 时请至少添加一个属性名以区分规格",
    })
  }
  const seenSkus = new Set<string>()
  const seenCombos = new Map<string, string>()

  for (const variant of selectedVariants) {
    const idx = draft.variants.findIndex((item) => item.skuCode === variant.skuCode)
    const platformSku = variant.platformSku.trim()
    if (!platformSku) {
      issues.push({
        code: "PLATFORM_SKU_REQUIRED",
        severity: "ERROR",
        scope: "VARIANT",
        fieldPath: `variants[${idx}].platformSku`,
        targetCode: variant.skuCode,
        title: `${variant.skuCode} 缺少平台 SKU`,
        message: "请填写平台 SKU 编码",
      })
    } else if (seenSkus.has(platformSku)) {
      issues.push({
        code: "PLATFORM_SKU_DUPLICATE",
        severity: "ERROR",
        scope: "VARIANT",
        fieldPath: `variants[${idx}].platformSku`,
        targetCode: variant.skuCode,
        title: `平台 SKU 重复：${platformSku}`,
        message: "同一商品内平台 SKU 不可重复",
      })
    } else {
      seenSkus.add(platformSku)
    }

    if (optionTitles.length > 0) {
      const missingOpt = optionTitles.find(
        (t) => !findOptionValueCaseInsensitive(variant.options, t),
      )
      if (missingOpt) {
        issues.push({
          code: "VARIANT_OPTION_MISSING",
          severity: "ERROR",
          scope: "VARIANT",
          fieldPath: `variants[${idx}].options`,
          targetCode: variant.skuCode,
          title: `${variant.skuCode} 缺少规格值`,
          message: `请补全「${missingOpt}」`,
        })
      } else {
        const comboKey = optionTitles
          .map(
            (t) =>
              `${t.toLowerCase()}=${findOptionValueCaseInsensitive(variant.options, t).toLowerCase()}`,
          )
          .join("|")
        const existed = seenCombos.get(comboKey)
        if (existed) {
          issues.push({
            code: "VARIANT_OPTION_DUPLICATE",
            severity: "ERROR",
            scope: "VARIANT",
            fieldPath: `variants[${idx}].options`,
            targetCode: variant.skuCode,
            title: `${variant.skuCode} 规格组合重复`,
            message: `与 ${existed} 的规格组合相同`,
          })
        } else {
          seenCombos.set(comboKey, variant.skuCode)
        }
      }
    }

    const negativePrice = variant.prices.find((p) => {
      const num = Number(p.amount)
      return Number.isNaN(num) || num < 0
    })
    if (negativePrice) {
      issues.push({
        code: "PRICE_INVALID",
        severity: "ERROR",
        scope: "VARIANT",
        fieldPath: `variants[${idx}].prices`,
        targetCode: variant.skuCode,
        title: `${variant.skuCode} 售价无效`,
        message: "请输入大于等于 0 的数值",
      })
    }

    const hasValidRegionPrice = variant.prices.some((p) => {
      const num = Number(p.amount)
      return (
        regionCurrencySet.has(p.currencyCode.trim().toLowerCase()) && !Number.isNaN(num) && num >= 0
      )
    })
    if (!hasValidRegionPrice) {
      issues.push({
        code: "PRICE_CURRENCY_REQUIRED",
        severity: "ERROR",
        scope: "VARIANT",
        fieldPath: `variants[${idx}].prices`,
        targetCode: variant.skuCode,
        title: `${variant.skuCode} 缺少售价`,
        message: `${currencyLabel} 至少填一个`,
      })
    }

    const stock = sellableStockBySku[variant.skuCode]
    if (stock === 0) {
      issues.push({
        code: "SELLABLE_STOCK_ZERO",
        severity: "WARNING",
        scope: "VARIANT",
        fieldPath: `variants[${idx}]`,
        targetCode: variant.skuCode,
        title: `${variant.skuCode} 当前缺货`,
        message: "前台将显示缺货",
      })
    }
  }

  return issues
}

export function mergeIssues(
  localIssues: PublishValidationIssue[],
  serverIssues: PublishValidationIssue[],
): PublishValidationIssue[] {
  const result: PublishValidationIssue[] = []
  const seen = new Set<string>()
  for (const item of [...localIssues, ...serverIssues]) {
    const key = `${item.code}|${item.fieldPath}|${item.targetCode ?? ""}`
    if (!seen.has(key)) {
      seen.add(key)
      result.push(item)
    }
  }
  return result
}

/**
 * 纯前端定位映射：将后端语义 `fieldPath` / `targetCode` 转为工作台本地表单元素 ID。
 */
export function resolveIssueAnchorId(issue: PublishValidationIssue): string {
  if (issue.scope === "SPU") {
    if (issue.fieldPath.startsWith("handle")) return "field-handle"
    if (issue.fieldPath.startsWith("description")) return "field-description"
    return "field-title"
  }
  if (issue.scope === "IMAGES") {
    return "field-images"
  }
  if (issue.scope === "CHANNEL_CONFIG") {
    if (issue.fieldPath.includes("shippingProfile")) return "field-shipping-profile"
    if (issue.fieldPath.includes("salesChannel")) return "field-sales-channels"
    return "field-channel-section"
  }
  if (issue.scope === "VARIANT" && issue.fieldPath === "options") {
    return "field-options-section"
  }
  if (issue.scope === "VARIANT" && issue.targetCode) {
    return `variant-row-${issue.targetCode}`
  }
  return "field-variants-section"
}
