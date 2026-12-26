import {
  PublishPrecheckResponseSchema,
  SpuChannelListingResponseSchema,
  SpuPublishLogResponseSchema,
  SpuPublishStatusSchema,
} from "@/lib/schemas/spu-publish"
import { describe, expect, it } from "vitest"

describe("spu-publish 契约校验", () => {
  it("严格校验 SpuChannelListingResponseSchema 并拒绝多余字段", () => {
    expect(SpuPublishStatusSchema.options).toEqual([
      "DRAFT",
      "PUBLISHING",
      "PUBLISHED",
      "PUBLISH_FAILED",
      "UNPUBLISHED",
    ])

    const listing = {
      id: 1,
      spuCode: "SPU-TEE-1",
      shopCode: "MEDUSA",
      salesPlatform: "INDEPENDENT",
      publishStatus: "DRAFT",
      targetStatus: "published",
      title: "Classic Tee",
      subtitle: null,
      handle: "waves-medusa-spu-tee-1",
      description: "Cotton tee",
      thumbnailUrl: "https://img.example/1.png",
      imageUrls: ["https://img.example/1.png"],
      options: [{ title: "Color", values: ["Black"] }],
      channelConfig: {
        salesChannelIds: ["sc_1"],
        shippingProfileId: "sp_1",
        categoryIds: [],
        discountable: true,
        weight: null,
        length: null,
        width: null,
        height: null,
        originCountry: null,
        hsCode: null,
        material: null,
      },
      variants: [
        {
          skuCode: "TEE-BLK-M",
          platformSku: "TEE-BLK-M",
          variantTitle: "Black",
          selected: true,
          options: { Color: "Black" },
          prices: [{ currencyCode: "usd", amount: 29.5 }],
          allowBackorder: false,
          barcode: null,
          externalVariantId: null,
        },
      ],
      externalProductId: null,
      lastPublishRequestId: null,
      lastErrorCode: null,
      lastErrorMessage: null,
      lastPublishedAt: null,
      createdAt: "2026-12-26T10:00:00",
      updatedAt: "2026-12-26T10:00:00",
    }

    expect(SpuChannelListingResponseSchema.parse(listing)).toEqual(listing)
    expect(SpuChannelListingResponseSchema.safeParse({ ...listing, extra: true }).success).toBe(
      false,
    )
  })

  it("PublishPrecheckResponseSchema 严格校验并拒绝后端泄露 jumpAnchor", () => {
    const issue = {
      code: "SHIPPING_PROFILE_REQUIRED",
      severity: "ERROR",
      scope: "CHANNEL_CONFIG",
      fieldPath: "channelConfig.shippingProfileId",
      targetCode: "MEDUSA",
      title: "未选择运费方案",
      message: "买家结账无法匹配物流",
    }
    const resp = {
      publishable: false,
      blockingCount: 1,
      warningCount: 0,
      channelReachable: true,
      issues: [issue],
    }

    expect(PublishPrecheckResponseSchema.parse(resp)).toEqual(resp)
    expect(
      PublishPrecheckResponseSchema.safeParse({
        ...resp,
        issues: [{ ...issue, jumpAnchor: "field-shipping-profile" }],
      }).success,
    ).toBe(false)
  })

  it("SpuPublishLogResponseSchema 严格校验步骤日志与原始报错字段", () => {
    const log = {
      id: 9,
      listingId: 1,
      publishRequestId: "PUB-MEDUSA-SPU-TEE-1",
      action: "CREATE_OR_UPDATE",
      status: "FAILED",
      errorCode: "SKU_CONFLICT",
      errorSummary: "SKU 在 Medusa 中已存在（HTTP 400）",
      stepLogs: [
        {
          step: "create_product",
          label: "创建商品",
          status: "FAILED",
          durationMs: 120,
          httpStatus: 400,
          detail: "SKU 冲突",
          rawError: '{"message":"Variant sku already exists"}',
        },
      ],
      operatorName: "admin",
      startedAt: "2026-12-26T10:00:00",
      finishedAt: "2026-12-26T10:00:01",
    }

    expect(SpuPublishLogResponseSchema.parse(log)).toEqual(log)
    expect(SpuPublishLogResponseSchema.safeParse({ ...log, extra: 1 }).success).toBe(false)
  })
})
