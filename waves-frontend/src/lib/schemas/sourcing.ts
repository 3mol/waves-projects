import { z } from "zod"
import { pageSchema } from "./common"

const DecimalValue = z.union([z.number(), z.string()])

export const SourcingTriggerModeSchema = z.enum(["OFFER_URLS"])
export type SourcingTriggerMode = z.infer<typeof SourcingTriggerModeSchema>

export const SourcingJobStatusSchema = z.enum([
  "PENDING",
  "RUNNING",
  "SUCCEEDED",
  "PARTIAL_FAILED",
  "FAILED",
])
export type SourcingJobStatus = z.infer<typeof SourcingJobStatusSchema>

export const SourcingJobStatusLabels: Record<SourcingJobStatus, string> = {
  PENDING: "排队中",
  RUNNING: "采集中",
  SUCCEEDED: "已完成",
  PARTIAL_FAILED: "部分成功",
  FAILED: "失败",
}

export const SourcingDraftStatusSchema = z.enum(["DRAFT", "IMPORTED", "IGNORED"])
export type SourcingDraftStatus = z.infer<typeof SourcingDraftStatusSchema>

export const SourcingDraftStatusLabels: Record<SourcingDraftStatus, string> = {
  DRAFT: "待清洗",
  IMPORTED: "已入库",
  IGNORED: "已忽略",
}

export const SpecMappingModeSchema = z.enum(["AUTO_CREATE", "MAP_EXISTING"])
export type SpecMappingMode = z.infer<typeof SpecMappingModeSchema>

export const SpecMappingModeLabels: Record<SpecMappingMode, string> = {
  AUTO_CREATE: "自动新建 TEXT 属性",
  MAP_EXISTING: "映射已有属性",
}

export const SourcingMediaRoleSchema = z.enum(["MAIN", "SKU", "DETAIL"])
export type SourcingMediaRole = z.infer<typeof SourcingMediaRoleSchema>

export const SourcingMediaStatusSchema = z.enum(["READY", "FAILED"])
export type SourcingMediaStatus = z.infer<typeof SourcingMediaStatusSchema>

export const SourcingMediaAssetDtoSchema = z
  .object({
    sourceUrl: z.string(),
    sourceUrlHash: z.string(),
    role: SourcingMediaRoleSchema,
    sortOrder: z.number(),
    uploaderProvider: z.string(),
    assetCode: z.string().nullable(),
    accessPath: z.string().nullable(),
    contentType: z.string().nullable(),
    sizeBytes: z.number().nullable(),
    status: SourcingMediaStatusSchema,
    errorMessage: z.string().nullable(),
  })
  .strict()
export type SourcingMediaAssetDto = z.infer<typeof SourcingMediaAssetDtoSchema>

export const SourcingMediaUploaderInfoDtoSchema = z
  .object({
    providerCode: z.string(),
    available: z.boolean(),
    unavailableReason: z.string().nullable(),
  })
  .strict()
export type SourcingMediaUploaderInfoDto = z.infer<typeof SourcingMediaUploaderInfoDtoSchema>

export const PriceTierDtoSchema = z
  .object({
    minQuantity: z.number(),
    maxQuantity: z.number().nullable(),
    price: DecimalValue,
  })
  .strict()
export type PriceTierDto = z.infer<typeof PriceTierDtoSchema>

export const SourcingAttributeDtoSchema = z
  .object({
    name: z.string(),
    value: z.string(),
    nameTranslated: z.string().nullable(),
    valueTranslated: z.string().nullable(),
  })
  .strict()
export type SourcingAttributeDto = z.infer<typeof SourcingAttributeDtoSchema>

export const VariantOptionDtoSchema = z
  .object({
    name: z.string(),
    values: z.array(z.string()),
    nameTranslated: z.string().nullable(),
    valuesTranslated: z.array(z.string()),
  })
  .strict()
export type VariantOptionDto = z.infer<typeof VariantOptionDtoSchema>

export const SpecMappingDtoSchema = z
  .object({
    sourceAxisName: z.string(),
    sourceAxisNameTranslated: z.string().nullable(),
    mode: SpecMappingModeSchema,
    targetAttributeCode: z.string().nullable(),
    newAttributeName: z.string().nullable(),
  })
  .strict()
export type SpecMappingDto = z.infer<typeof SpecMappingDtoSchema>

export const SourcingSkuDraftDtoSchema = z
  .object({
    sourceSkuId: z.string().nullable(),
    skuCode: z.string(),
    name: z.string(),
    type: z.string(),
    specs: z.record(z.string(), z.string()),
    costPriceCny: DecimalValue,
    salePrice: DecimalValue,
    sourceStock: z.number().nullable(),
    selected: z.boolean(),
    imageUrl: z.string().nullable(),
    sourceImageUrl: z.string().nullable(),
    mediaAssetCode: z.string().nullable(),
  })
  .strict()
export type SourcingSkuDraftDto = z.infer<typeof SourcingSkuDraftDtoSchema>

export const SupplierSummaryDtoSchema = z
  .object({
    companyName: z.string().nullable(),
    companyNameTranslated: z.string().nullable(),
    memberId: z.string().nullable(),
    shopUrl: z.string().nullable(),
    businessType: z.string().nullable(),
    isFactory: z.boolean().nullable(),
    badge: z.string().nullable(),
    trustPassYears: z.number().nullable(),
    isTrustPassMember: z.boolean().nullable(),
    province: z.string().nullable(),
    city: z.string().nullable(),
    shipsFrom: z.string().nullable(),
    repurchaseRatePercent: DecimalValue.nullable(),
    scores: z.record(z.string(), DecimalValue),
  })
  .strict()
export type SupplierSummaryDto = z.infer<typeof SupplierSummaryDtoSchema>

export const SourcingProviderInfoDtoSchema = z
  .object({
    providerCode: z.string(),
    available: z.boolean(),
    unavailableReason: z.string().nullable(),
  })
  .strict()
export type SourcingProviderInfoDto = z.infer<typeof SourcingProviderInfoDtoSchema>

export const SourcingProvidersResponseSchema = z
  .object({
    providers: z.array(SourcingProviderInfoDtoSchema),
    mediaUploaders: z.array(SourcingMediaUploaderInfoDtoSchema),
    maxUrlsPerJob: z.number(),
    maxChargeUsd: DecimalValue,
    defaultMediaUploader: z.string(),
  })
  .strict()
export type SourcingProvidersResponse = z.infer<typeof SourcingProvidersResponseSchema>

export const SourcingJobItemResultDtoSchema = z
  .object({
    offerId: z.string().nullable(),
    status: z.string(),
    draftCode: z.string().nullable(),
    mediaCollectionName: z.string().nullable(),
    imagesReadyCount: z.number(),
    imagesFailedCount: z.number(),
    errorCode: z.string().nullable(),
    errorMessage: z.string().nullable(),
  })
  .strict()
export type SourcingJobItemResultDto = z.infer<typeof SourcingJobItemResultDtoSchema>

export const SourcingJobResultSummaryDtoSchema = z
  .object({
    invalidInputs: z.array(z.string()),
    items: z.array(SourcingJobItemResultDtoSchema),
  })
  .strict()
export type SourcingJobResultSummaryDto = z.infer<typeof SourcingJobResultSummaryDtoSchema>

export const SourcingJobResponseSchema = z
  .object({
    id: z.number().nullable(),
    jobCode: z.string(),
    sourcePlatform: z.string(),
    provider: z.string(),
    triggerMode: SourcingTriggerModeSchema,
    status: SourcingJobStatusSchema,
    externalRunId: z.string().nullable(),
    externalDatasetId: z.string().nullable(),
    totalRequested: z.number(),
    succeededCount: z.number(),
    failedCount: z.number(),
    estimatedCostUsd: DecimalValue,
    errorMessage: z.string().nullable(),
    operatorName: z.string().nullable(),
    resultSummary: SourcingJobResultSummaryDtoSchema,
    startedAt: z.string().nullable(),
    finishedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SourcingJobResponse = z.infer<typeof SourcingJobResponseSchema>

export const SourcingJobPageSchema = pageSchema(SourcingJobResponseSchema)

export const SourcingDraftSummaryResponseSchema = z
  .object({
    id: z.number().nullable(),
    draftCode: z.string(),
    latestJobCode: z.string().nullable(),
    mediaCollectionName: z.string().nullable(),
    mediaFailedCount: z.number(),
    sourcePlatform: z.string(),
    sourceOfferId: z.string(),
    sourceUrl: z.string(),
    draftStatus: SourcingDraftStatusSchema,
    title: z.string(),
    titleTranslated: z.string().nullable(),
    targetCategoryCode: z.string(),
    targetSpuCode: z.string(),
    thumbnailUrl: z.string().nullable(),
    currency: z.string(),
    priceMin: DecimalValue.nullable(),
    priceMax: DecimalValue.nullable(),
    minOrderQuantity: z.number().nullable(),
    unitWeightKg: DecimalValue.nullable(),
    skuCount: z.number(),
    selectedSkuCount: z.number(),
    supplierBadge: z.string().nullable(),
    supplierCompanyName: z.string().nullable(),
    importedSpuCode: z.string().nullable(),
    updatedAt: z.string(),
    createdAt: z.string(),
  })
  .strict()
export type SourcingDraftSummaryResponse = z.infer<typeof SourcingDraftSummaryResponseSchema>

export const SourcingDraftPageSchema = pageSchema(SourcingDraftSummaryResponseSchema)

export const SourcingDraftDetailResponseSchema = z
  .object({
    id: z.number().nullable(),
    draftCode: z.string(),
    latestJobCode: z.string().nullable(),
    mediaCollectionName: z.string().nullable(),
    mediaAssets: z.array(SourcingMediaAssetDtoSchema),
    sourcePlatform: z.string(),
    sourceOfferId: z.string(),
    sourceUrl: z.string(),
    draftStatus: SourcingDraftStatusSchema,
    title: z.string(),
    titleTranslated: z.string().nullable(),
    description: z.string(),
    brand: z.string(),
    targetCategoryCode: z.string(),
    targetSpuCode: z.string(),
    thumbnailUrl: z.string().nullable(),
    imageUrls: z.array(z.string()),
    detailImageUrls: z.array(z.string()),
    currency: z.string(),
    priceType: z.string().nullable(),
    priceMin: DecimalValue.nullable(),
    priceMax: DecimalValue.nullable(),
    minOrderQuantity: z.number().nullable(),
    unitWeightKg: DecimalValue.nullable(),
    shippingFeeCny: DecimalValue.nullable(),
    dropshippingSupported: z.boolean().nullable(),
    priceTiers: z.array(PriceTierDtoSchema),
    supplier: SupplierSummaryDtoSchema,
    attributes: z.array(SourcingAttributeDtoSchema),
    variantOptions: z.array(VariantOptionDtoSchema),
    specMappings: z.array(SpecMappingDtoSchema),
    skuDrafts: z.array(SourcingSkuDraftDtoSchema),
    rawPayloadJson: z.string(),
    importedSpuCode: z.string().nullable(),
    importedSkuCodes: z.array(z.string()),
    importedAt: z.string().nullable(),
    createdAt: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type SourcingDraftDetailResponse = z.infer<typeof SourcingDraftDetailResponseSchema>

export const SourcingImportResponseSchema = z
  .object({
    draftCode: z.string(),
    spuCode: z.string(),
    skuCodes: z.array(z.string()),
    createdAttributeCodes: z.array(z.string()),
    imageCount: z.number(),
    importedAt: z.string(),
  })
  .strict()
export type SourcingImportResponse = z.infer<typeof SourcingImportResponseSchema>

export interface CreateSourcingJobRequest {
  offerUrls: string[]
  provider: string
  mediaUploader?: string | null
  translateTo?: string | null
  includeDetailImages?: boolean
}

export interface UpdateSourcingDraftRequest {
  title: string
  description: string
  brand: string
  targetCategoryCode: string
  targetSpuCode: string
  thumbnailUrl: string | null
  imageUrls: string[]
  specMappings: SpecMappingDto[]
  skuDrafts: SourcingSkuDraftDto[]
}
