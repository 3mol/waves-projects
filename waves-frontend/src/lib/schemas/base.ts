import { z } from "zod"
import { SalesPlatformSchema, pageSchema } from "./common"

export const DictTypeResponseSchema = z
  .object({
    id: z.number().nullable(),
    code: z.string(),
    name: z.string(),
    description: z.string(),
    builtIn: z.boolean(),
    status: z.number(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type DictTypeResponse = z.infer<typeof DictTypeResponseSchema>

export const DictTypePageSchema = pageSchema(DictTypeResponseSchema)

export type CreateDictTypeRequest = {
  code: string
  name: string
  description?: string
}

export type UpdateDictTypeRequest = {
  name: string
  description?: string
  status: number
}

export const DictItemResponseSchema = z
  .object({
    id: z.number().nullable(),
    dictTypeCode: z.string(),
    itemCode: z.string(),
    itemLabel: z.string(),
    sortOrder: z.number(),
    extraJson: z.string().nullable(),
    status: z.number(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type DictItemResponse = z.infer<typeof DictItemResponseSchema>

export type CreateDictItemRequest = {
  itemCode: string
  itemLabel: string
  sortOrder?: number
  extraJson?: string | null
}

export type UpdateDictItemRequest = {
  itemLabel: string
  sortOrder?: number
  extraJson?: string | null
  status: number
}

export const DictOptionResponseSchema = z
  .object({
    code: z.string(),
    label: z.string(),
  })
  .strict()
export type DictOptionResponse = z.infer<typeof DictOptionResponseSchema>

export const DictValidationResponseSchema = z
  .object({
    typeCode: z.string(),
    valid: z.boolean(),
    invalidCodes: z.array(z.string()),
  })
  .strict()
export type DictValidationResponse = z.infer<typeof DictValidationResponseSchema>

export const SecretTypeSchema = z.enum(["MEDUSA", "AMAZON", "SHOPIFY", "EBAY", "WALMART"])
export type SecretType = z.infer<typeof SecretTypeSchema>

export const SecretTypeLabels: Record<SecretType, string> = {
  MEDUSA: "Medusa",
  AMAZON: "Amazon SP-API",
  SHOPIFY: "Shopify",
  EBAY: "eBay",
  WALMART: "Walmart",
}

export const PLATFORM_SECRET_TYPES: Record<z.infer<typeof SalesPlatformSchema>, SecretType[]> = {
  INDEPENDENT: ["MEDUSA"],
  AMAZON: ["AMAZON"],
  SHOPIFY: ["SHOPIFY"],
  EBAY: ["EBAY"],
  WALMART: ["WALMART"],
}

export const MedusaPlatformSecretSchema = z
  .object({
    type: z.literal("MEDUSA"),
    secretApiKey: z.string(),
    baseUrl: z.string().nullable().optional(),
  })
  .strict()

export const AmazonPlatformSecretSchema = z
  .object({
    type: z.literal("AMAZON"),
    clientId: z.string(),
    clientSecret: z.string(),
    refreshToken: z.string(),
    sellerId: z.string().nullable().optional(),
    marketplaceId: z.string().nullable().optional(),
  })
  .strict()

export const ShopifyPlatformSecretSchema = z
  .object({
    type: z.literal("SHOPIFY"),
    accessToken: z.string(),
    apiSecretKey: z.string(),
    storeDomain: z.string().nullable().optional(),
  })
  .strict()

export const EbayPlatformSecretSchema = z
  .object({
    type: z.literal("EBAY"),
    appId: z.string(),
    certId: z.string(),
    devId: z.string().nullable().optional(),
    refreshToken: z.string(),
  })
  .strict()

export const WalmartPlatformSecretSchema = z
  .object({
    type: z.literal("WALMART"),
    clientId: z.string(),
    clientSecret: z.string(),
  })
  .strict()

export const PlatformSecretSchema = z.discriminatedUnion("type", [
  MedusaPlatformSecretSchema,
  AmazonPlatformSecretSchema,
  ShopifyPlatformSecretSchema,
  EbayPlatformSecretSchema,
  WalmartPlatformSecretSchema,
])
export type PlatformSecret = z.infer<typeof PlatformSecretSchema>

export const ShopSecretConfigSchema = z
  .object({
    authorized: z.boolean(),
    secret: PlatformSecretSchema.nullable(),
  })
  .strict()
export type ShopSecretConfig = z.infer<typeof ShopSecretConfigSchema>

export const ShopResponseSchema = z
  .object({
    id: z.number().nullable(),
    shopCode: z.string(),
    shopName: z.string(),
    salesPlatform: SalesPlatformSchema,
    countryCode: z.string().nullable(),
    status: z.number(),
    platformConfigJson: z.string().nullable(),
    secretConfig: ShopSecretConfigSchema,
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ShopResponse = z.infer<typeof ShopResponseSchema>

export const ShopPageSchema = pageSchema(ShopResponseSchema)

export type CreateShopRequest = {
  shopCode: string
  shopName: string
  salesPlatform: z.infer<typeof SalesPlatformSchema>
  countryCode?: string | null
  platformConfigJson?: string | null
  secretConfig?: ShopSecretConfig | null
}

export type UpdateShopRequest = {
  shopName: string
  salesPlatform: z.infer<typeof SalesPlatformSchema>
  countryCode?: string | null
  status: number
  platformConfigJson?: string | null
  secretConfig?: ShopSecretConfig | null
}

// 阶段 3 第 3 站：汇率主数据
const BigDecimal = z.union([z.number(), z.string()])

export const ExchangeRateSourceSchema = z.enum(["MANUAL", "SYSTEM_SEED", "IDENTITY"])
export type ExchangeRateSource = z.infer<typeof ExchangeRateSourceSchema>
export const ExchangeRateSourceLabels: Record<ExchangeRateSource, string> = {
  MANUAL: "手工维护",
  SYSTEM_SEED: "系统预置",
  IDENTITY: "同币种恒等",
}

export const ExchangeRateResponseSchema = z
  .object({
    id: z.number().nullable(),
    fromCurrency: z.string(),
    toCurrency: z.string(),
    rate: BigDecimal,
    effectiveDate: z.string(),
    source: ExchangeRateSourceSchema,
    remark: z.string().nullable().optional(),
    status: z.number(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type ExchangeRateResponse = z.infer<typeof ExchangeRateResponseSchema>
export const ExchangeRatePageSchema = pageSchema(ExchangeRateResponseSchema)

export const ResolvedExchangeRateResponseSchema = z
  .object({
    fromCurrency: z.string(),
    toCurrency: z.string(),
    rate: BigDecimal,
    effectiveDate: z.string(),
    asOfDate: z.string(),
    inverted: z.boolean(),
    source: ExchangeRateSourceSchema,
  })
  .strict()
export type ResolvedExchangeRateResponse = z.infer<typeof ResolvedExchangeRateResponseSchema>

export type CreateExchangeRateRequest = {
  fromCurrency: string
  toCurrency: string
  rate: number
  effectiveDate: string
  remark?: string | null
}

export type UpdateExchangeRateRequest = {
  rate: number
  effectiveDate: string
  status: number
  remark?: string | null
}
