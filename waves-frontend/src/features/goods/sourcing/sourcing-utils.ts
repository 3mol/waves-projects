import type { SourcingSkuDraftDto, SpecMappingDto } from "@/lib/schemas/sourcing"

export interface ParsedOfferPreview {
  offerIds: string[]
  invalidInputs: string[]
  duplicateCount: number
  estimatedCostUsd: number
}

const PURE_ID_REGEX = /^\d{6,20}$/
const OFFER_URL_REGEX =
  /https?:\/\/(?:detail|m|qr|work)\.1688\.com\/offer\/(\d{6,20})\.html(?:[?#].*)?/i
const FALLBACK_OFFER_PATH_REGEX = /1688\.com\/offer\/(\d{6,20})/i

export const APIFY_COST_PER_OFFER_USD = 0.002

export function extractOfferId(input: string): string | null {
  const trimmed = input.trim()
  if (!trimmed) return null
  if (PURE_ID_REGEX.test(trimmed)) return trimmed
  const match = OFFER_URL_REGEX.exec(trimmed)
  if (match?.[1]) return match[1]
  const fallback = FALLBACK_OFFER_PATH_REGEX.exec(trimmed)
  return fallback?.[1] ?? null
}

/**
 * 实时解析用户输入的多行 1688 链接 / 纯数字 offerId，返回去重列表、无效条目与预估 Apify 费用。
 */
export function parseOfferInputPreview(rawText: string): ParsedOfferPreview {
  const tokens = rawText.split(/[\n\r,;，；]+/)
  const seen = new Set<string>()
  const offerIds: string[] = []
  const invalidInputs: string[] = []
  let duplicateCount = 0

  for (const raw of tokens) {
    const token = raw.trim()
    if (!token) continue
    const offerId = extractOfferId(token)
    if (!offerId) {
      invalidInputs.push(token)
      continue
    }
    if (seen.has(offerId)) {
      duplicateCount++
      continue
    }
    seen.add(offerId)
    offerIds.push(offerId)
  }

  return {
    offerIds,
    invalidInputs,
    duplicateCount,
    estimatedCostUsd: Number((offerIds.length * APIFY_COST_PER_OFFER_USD).toFixed(4)),
  }
}

export function toNumeric(value: number | string | null | undefined): number {
  if (typeof value === "number") return Number.isFinite(value) ? value : 0
  if (typeof value === "string") {
    const parsed = Number.parseFloat(value)
    return Number.isFinite(parsed) ? parsed : 0
  }
  return 0
}

/**
 * 一键公式算价：salePrice = max(0, round2(costPriceCny * multiplier + markup))
 */
export function applyFormulaPricing(
  skus: SourcingSkuDraftDto[],
  multiplier: number,
  markup: number,
  onlySelected = true,
): SourcingSkuDraftDto[] {
  const safeMult = Number.isFinite(multiplier) ? multiplier : 1
  const safeMarkup = Number.isFinite(markup) ? markup : 0
  return skus.map((sku) => {
    if (onlySelected && !sku.selected) return sku
    const cost = toNumeric(sku.costPriceCny)
    const computed = Math.max(0, Math.round((cost * safeMult + safeMarkup) * 100) / 100)
    return { ...sku, salePrice: computed }
  })
}

export interface DraftImportInput {
  targetCategoryCode: string
  targetSpuCode: string
  title: string
  brand: string
  specMappings: SpecMappingDto[]
  skuDrafts: SourcingSkuDraftDto[]
}

/**
 * 与后端 SourcingImportService 8 项阻断校验保持对齐的客户端即时校验。
 */
export function validateDraftBeforeImport(draft: DraftImportInput): string[] {
  const issues: string[] = []
  if (!draft.targetCategoryCode.trim()) {
    issues.push("请选择目标商品类目")
  }
  if (!draft.targetSpuCode.trim()) {
    issues.push("请填写目标 SPU 编码")
  }
  if (!draft.title.trim()) {
    issues.push("请填写商品标题")
  }
  if (!draft.brand.trim()) {
    issues.push("请填写品牌（SPU 必填项）")
  }

  const selectedSkus = draft.skuDrafts.filter((s) => s.selected)
  if (selectedSkus.length === 0) {
    issues.push("请至少勾选 1 条要创建的 SKU")
  } else {
    const seenCodes = new Set<string>()
    for (const sku of selectedSkus) {
      const code = sku.skuCode.trim()
      if (!code) {
        issues.push("勾选的 SKU 中存在空编码")
      } else if (seenCodes.has(code)) {
        issues.push(`草稿内存在重复 SKU 编码：${code}`)
      } else {
        seenCodes.add(code)
      }
      if (!sku.name.trim()) {
        issues.push(`SKU ${code || "(未命名)"} 缺少名称`)
      }
      if (toNumeric(sku.salePrice) < 0) {
        issues.push(`SKU ${code || "(未命名)"} 售价不能为负数`)
      }
    }
  }

  for (const mapping of draft.specMappings) {
    if (mapping.mode === "MAP_EXISTING" && !mapping.targetAttributeCode?.trim()) {
      issues.push(`规格轴「${mapping.sourceAxisName}」选择了映射已有属性，但尚未选择属性编码`)
    }
  }

  return Array.from(new Set(issues))
}

export function formatBytes(bytes: number | null | undefined): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return "-"
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

export function formatSupplierBadge(badge: string | null | undefined): string | null {
  switch (badge) {
    case "super_factory":
      return "超级工厂"
    case "verified_merchant":
      return "实力商家"
    case "origin_flagship":
      return "源头旗舰"
    default:
      return null
  }
}
