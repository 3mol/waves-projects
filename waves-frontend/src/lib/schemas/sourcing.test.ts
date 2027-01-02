import {
  SourcingDraftDetailResponseSchema,
  SourcingImportResponseSchema,
  SourcingJobResponseSchema,
  SourcingProvidersResponseSchema,
} from "@/lib/schemas/sourcing"
import { describe, expect, it } from "vitest"

describe("sourcing Zod strict schemas", () => {
  it("parses providers, jobs, drafts with mediaAssets, and import responses", () => {
    const providers = {
      providers: [{ providerCode: "APIFY_1688", available: true, unavailableReason: null }],
      mediaUploaders: [{ providerCode: "BASE_ASSET", available: true, unavailableReason: null }],
      maxUrlsPerJob: 20,
      maxChargeUsd: "0.20",
      defaultMediaUploader: "BASE_ASSET",
    }
    expect(SourcingProvidersResponseSchema.parse(providers).defaultMediaUploader).toBe("BASE_ASSET")

    const job = {
      id: 1,
      jobCode: "SRC-20270102-ABC123",
      sourcePlatform: "1688",
      provider: "MOCK_1688",
      triggerMode: "OFFER_URLS",
      status: "SUCCEEDED",
      externalRunId: "mock-run-1",
      externalDatasetId: "mock-ds-1",
      totalRequested: 1,
      succeededCount: 1,
      failedCount: 0,
      estimatedCostUsd: 0,
      errorMessage: null,
      operatorName: "admin",
      resultSummary: {
        invalidInputs: [],
        items: [
          {
            offerId: "1016049101328",
            status: "SUCCEEDED",
            draftCode: "DRF-1688-1016049101328",
            mediaCollectionName: "1688-1016049101328-披萨铲不锈钢蛋糕铲",
            imagesReadyCount: 8,
            imagesFailedCount: 0,
            errorCode: null,
            errorMessage: null,
          },
        ],
      },
      startedAt: "2027-01-02T15:00:00",
      finishedAt: "2027-01-02T15:00:01",
      createdAt: "2027-01-02T15:00:00",
      updatedAt: "2027-01-02T15:00:01",
    }
    expect(SourcingJobResponseSchema.parse(job).succeededCount).toBe(1)

    const draft = {
      id: 1,
      draftCode: "DRF-1688-1016049101328",
      latestJobCode: "SRC-20270102-ABC123",
      mediaCollectionName: "1688-1016049101328-披萨铲不锈钢蛋糕铲",
      mediaAssets: [
        {
          sourceUrl: "https://cbu01.alicdn.com/main.jpg",
          sourceUrlHash: "abc123",
          role: "MAIN",
          sortOrder: 0,
          uploaderProvider: "BASE_ASSET",
          assetCode: "AST-20270102-1234",
          accessPath: "/storage/waves-dev-public/public/goods/2027/01/main.jpg",
          contentType: "image/jpeg",
          sizeBytes: 24680,
          status: "READY",
          errorMessage: null,
        },
      ],
      sourcePlatform: "1688",
      sourceOfferId: "1016049101328",
      sourceUrl: "https://detail.1688.com/offer/1016049101328.html",
      draftStatus: "DRAFT",
      title: "披萨铲不锈钢蛋糕铲",
      titleTranslated: "Pizza Spatula",
      description: "",
      brand: "其它",
      targetCategoryCode: "",
      targetSpuCode: "SPU-1688-1016049101328",
      thumbnailUrl: "/storage/waves-dev-public/public/goods/2027/01/main.jpg",
      imageUrls: ["/storage/waves-dev-public/public/goods/2027/01/main.jpg"],
      detailImageUrls: [],
      currency: "CNY",
      priceType: "per_variant",
      priceMin: "2.38",
      priceMax: 12.35,
      minOrderQuantity: 1,
      unitWeightKg: "0.07",
      shippingFeeCny: 5,
      dropshippingSupported: false,
      priceTiers: [{ minQuantity: 1, maxQuantity: 9, price: 2.38 }],
      supplier: {
        companyName: "揭阳市榕城区霖爵五金厂（个体工商户）",
        companyNameTranslated: null,
        memberId: "b2b-123",
        shopUrl: null,
        businessType: "生产加工",
        isFactory: true,
        badge: "verified_merchant",
        trustPassYears: 3,
        isTrustPassMember: true,
        province: "广东",
        city: "揭阳市",
        shipsFrom: "广东揭阳",
        repurchaseRatePercent: 25,
        scores: { overall: "4.8" },
      },
      attributes: [{ name: "品牌", value: "其它", nameTranslated: null, valueTranslated: null }],
      variantOptions: [
        { name: "规格", values: ["长柄", "短柄"], nameTranslated: null, valuesTranslated: [] },
      ],
      specMappings: [
        {
          sourceAxisName: "规格",
          sourceAxisNameTranslated: null,
          mode: "AUTO_CREATE",
          targetAttributeCode: null,
          newAttributeName: "规格",
        },
      ],
      skuDrafts: [
        {
          sourceSkuId: "opt-1",
          skuCode: "SKU-1688-1016049101328-1",
          name: "长柄",
          type: "SINGLE",
          specs: { 规格: "长柄" },
          costPriceCny: "2.38",
          salePrice: 9.9,
          sourceStock: null,
          selected: true,
          imageUrl: "/storage/waves-dev-public/public/goods/2027/01/sku1.jpg",
          sourceImageUrl: "https://cbu01.alicdn.com/sku1.jpg",
          mediaAssetCode: "AST-1",
        },
      ],
      rawPayloadJson: "{}",
      importedSpuCode: null,
      importedSkuCodes: [],
      importedAt: null,
      createdAt: "2027-01-02T15:00:00",
      updatedAt: "2027-01-02T15:00:00",
    }
    expect(SourcingDraftDetailResponseSchema.parse(draft).mediaAssets).toHaveLength(1)
    expect(() => SourcingDraftDetailResponseSchema.parse({ ...draft, bogus: 1 })).toThrow()

    expect(
      SourcingImportResponseSchema.parse({
        draftCode: "DRF-1688-1016049101328",
        spuCode: "SPU-1688-1016049101328",
        skuCodes: ["SKU-1688-1016049101328-1"],
        createdAttributeCodes: ["ATTR_SRC_12345678"],
        imageCount: 1,
        importedAt: "2027-01-02T15:05:00",
      }).spuCode,
    ).toBe("SPU-1688-1016049101328")
  })
})
