import { z } from "zod"
import { SalesPlatformSchema, pageSchema } from "./common"

export const SpuPublishStatusSchema = z.enum([
  "DRAFT",
  "PUBLISHING",
  "PUBLISHED",
  "PUBLISH_FAILED",
  "UNPUBLISHED",
])
export type SpuPublishStatus = z.infer<typeof SpuPublishStatusSchema>

export const SpuPublishStatusLabels: Record<SpuPublishStatus, string> = {
  DRAFT: "草稿",
  PUBLISHING: "发布中",
  PUBLISHED: "已发布",
  PUBLISH_FAILED: "发布失败",
  UNPUBLISHED: "已下架",
}

export const PublishActionSchema = z.enum(["CREATE_OR_UPDATE", "UNPUBLISH"])
export type PublishAction = z.infer<typeof PublishActionSchema>

export const PublishActionLabels: Record<PublishAction, string> = {
  CREATE_OR_UPDATE: "刊登更新",
  UNPUBLISH: "下架",
}

export const PublishIssueSeveritySchema = z.enum(["ERROR", "WARNING"])
export type PublishIssueSeverity = z.infer<typeof PublishIssueSeveritySchema>

export const PublishIssueScopeSchema = z.enum(["SPU", "CHANNEL_CONFIG", "VARIANT", "IMAGES"])
export type PublishIssueScope = z.infer<typeof PublishIssueScopeSchema>

export const PublishStepLogSchema = z
  .object({
    step: z.string(),
    label: z.string(),
    status: z.string(),
    durationMs: z.number(),
    httpStatus: z.number().nullable(),
    detail: z.string(),
    rawError: z.string().nullable(),
  })
  .strict()
export type PublishStepLog = z.infer<typeof PublishStepLogSchema>

export const PublishOptionDtoSchema = z
  .object({
    title: z.string(),
    values: z.array(z.string()),
  })
  .strict()
export type PublishOptionDto = z.infer<typeof PublishOptionDtoSchema>

const BigDecimalValue = z.union([z.number(), z.string()])

export const PublishPriceDtoSchema = z
  .object({
    currencyCode: z.string(),
    amount: BigDecimalValue,
  })
  .strict()
export type PublishPriceDto = z.infer<typeof PublishPriceDtoSchema>

export const PublishChannelConfigDtoSchema = z
  .object({
    salesChannelIds: z.array(z.string()),
    shippingProfileId: z.string().nullable(),
    categoryIds: z.array(z.string()),
    discountable: z.boolean(),
    weight: BigDecimalValue.nullable(),
    length: BigDecimalValue.nullable(),
    width: BigDecimalValue.nullable(),
    height: BigDecimalValue.nullable(),
    originCountry: z.string().nullable(),
    hsCode: z.string().nullable(),
    material: z.string().nullable(),
  })
  .strict()
export type PublishChannelConfigDto = z.infer<typeof PublishChannelConfigDtoSchema>

export const PublishVariantDtoSchema = z
  .object({
    skuCode: z.string(),
    platformSku: z.string(),
    variantTitle: z.string(),
    selected: z.boolean(),
    options: z.record(z.string(), z.string()),
    prices: z.array(PublishPriceDtoSchema),
    allowBackorder: z.boolean(),
    barcode: z.string().nullable(),
    externalVariantId: z.string().nullable(),
  })
  .strict()
export type PublishVariantDto = z.infer<typeof PublishVariantDtoSchema>

export const PublishValidationIssueSchema = z
  .object({
    code: z.string(),
    severity: PublishIssueSeveritySchema,
    scope: PublishIssueScopeSchema,
    fieldPath: z.string(),
    targetCode: z.string().nullable(),
    title: z.string(),
    message: z.string(),
  })
  .strict()
export type PublishValidationIssue = z.infer<typeof PublishValidationIssueSchema>

export const PublishPrecheckResponseSchema = z
  .object({
    publishable: z.boolean(),
    blockingCount: z.number(),
    warningCount: z.number(),
    channelReachable: z.boolean(),
    issues: z.array(PublishValidationIssueSchema),
  })
  .strict()
export type PublishPrecheckResponse = z.infer<typeof PublishPrecheckResponseSchema>

export const SpuChannelListingResponseSchema = z
  .object({
    id: z.number().nullable(),
    spuCode: z.string(),
    shopCode: z.string(),
    salesPlatform: SalesPlatformSchema,
    publishStatus: SpuPublishStatusSchema,
    targetStatus: z.string(),
    title: z.string(),
    subtitle: z.string().nullable(),
    handle: z.string(),
    description: z.string(),
    thumbnailUrl: z.string().nullable(),
    imageUrls: z.array(z.string()),
    options: z.array(PublishOptionDtoSchema),
    channelConfig: PublishChannelConfigDtoSchema,
    variants: z.array(PublishVariantDtoSchema),
    externalProductId: z.string().nullable(),
    lastPublishRequestId: z.string().nullable(),
    lastErrorCode: z.string().nullable(),
    lastErrorMessage: z.string().nullable(),
    lastPublishedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SpuChannelListingResponse = z.infer<typeof SpuChannelListingResponseSchema>
export const SpuChannelListingPageSchema = pageSchema(SpuChannelListingResponseSchema)

export const SpuPublishLogResponseSchema = z
  .object({
    id: z.number().nullable(),
    listingId: z.number(),
    publishRequestId: z.string(),
    action: PublishActionSchema,
    status: z.string(),
    errorCode: z.string().nullable(),
    errorSummary: z.string().nullable(),
    stepLogs: z.array(PublishStepLogSchema),
    operatorName: z.string().nullable(),
    startedAt: z.string(),
    finishedAt: z.string().nullable(),
  })
  .strict()
export type SpuPublishLogResponse = z.infer<typeof SpuPublishLogResponseSchema>

export type SaveSpuListingRequest = {
  title: string
  subtitle?: string | null
  handle: string
  description: string
  targetStatus: string
  thumbnailUrl?: string | null
  imageUrls: string[]
  options: PublishOptionDto[]
  channelConfig: PublishChannelConfigDto
  variants: PublishVariantDto[]
}

export type PrecheckChannelSnapshot = {
  reachable: boolean
  adapterEnabled: boolean
  enabledSalesChannelIds: string[]
  validShippingProfileIds: string[]
  regionCurrencyCodes: string[]
  sellableStockBySku: Record<string, number>
}

export type PrecheckSpuListingRequest = {
  channelSnapshot?: PrecheckChannelSnapshot | null
}
