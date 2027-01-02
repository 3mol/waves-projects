import { deleteAsset, listAssets } from "@/lib/api/assets"
import {
  MediaAssetSchema,
  formatFileSize,
  joinImageUrlList,
  resolveAbsoluteAssetUrl,
  splitImageUrlList,
  validateAssetFile,
} from "@/lib/schemas/asset"
import { afterEach, describe, expect, it, vi } from "vitest"

const SAMPLE_ASSET = {
  id: 1,
  assetCode: "AST-20261229-AAAA1111",
  originalName: "banner.png",
  assetType: "IMAGE" as const,
  bizScope: "GOODS" as const,
  visibility: "PUBLIC" as const,
  storageProvider: "s3",
  bucket: "waves-public",
  objectKey: "public/goods/2026/12/abc.png",
  contentType: "image/png",
  sizeBytes: 2048,
  sha256: "deadbeef",
  tags: "主图",
  createdBy: "admin",
  createdAt: "2026-12-29T12:00:00",
  updatedAt: "2026-12-29T12:00:00",
  accessPath: "/storage/public/goods/2026/12/abc.png",
  accessUrl: "http://work-pc:30080/storage/public/goods/2026/12/abc.png",
}

describe("asset schemas and helpers", () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it("validates MediaAssetSchema strictly and rejects unknown fields", () => {
    expect(MediaAssetSchema.parse(SAMPLE_ASSET).assetCode).toBe("AST-20261229-AAAA1111")
    expect(() => MediaAssetSchema.parse({ ...SAMPLE_ASSET, extraField: true })).toThrow()
  })

  it("formats file sizes and splits/joins image URL lists", () => {
    expect(formatFileSize(512)).toBe("512 B")
    expect(formatFileSize(2048)).toBe("2.0 KB")
    expect(formatFileSize(5 * 1024 * 1024)).toBe("5.0 MB")
    expect(splitImageUrlList(" https://a.com/1.png , , https://b.com/2.png ")).toEqual([
      "https://a.com/1.png",
      "https://b.com/2.png",
    ])
    expect(joinImageUrlList(["https://a.com/1.png", "  ", "https://b.com/2.png"])).toBe(
      "https://a.com/1.png, https://b.com/2.png",
    )
  })

  it("resolves absolute asset URLs for Tailscale, LAN IP, and fixed CDN", () => {
    expect(resolveAbsoluteAssetUrl(SAMPLE_ASSET)).toBe(
      "http://work-pc:30080/storage/public/goods/2026/12/abc.png",
    )
    expect(
      resolveAbsoluteAssetUrl(
        {
          accessPath: "/storage/public/goods/2026/12/abc.png",
          accessUrl: "/storage/public/goods/2026/12/abc.png",
        },
        "http://192.168.1.50:30080",
      ),
    ).toBe("http://192.168.1.50:30080/storage/public/goods/2026/12/abc.png")
    expect(
      resolveAbsoluteAssetUrl({
        accessPath: "https://cdn.waves.shop/public/goods/a.png",
        accessUrl: "https://cdn.waves.shop/public/goods/a.png",
      }),
    ).toBe("https://cdn.waves.shop/public/goods/a.png")
  })

  it("validates allowed extensions and size caps", () => {
    expect(validateAssetFile({ name: "hero.webp", size: 1024 })).toBeNull()
    expect(validateAssetFile({ name: "clip.mp4", size: 200 * 1024 * 1024 })).toBeNull()
    expect(validateAssetFile({ name: "xss.svg", size: 100 })).toContain("不支持")
    expect(validateAssetFile({ name: "big.png", size: 25 * 1024 * 1024 })).toContain("上限")
  })

  it("calls listAssets and deleteAsset through gateway /api prefix", async () => {
    const fetchMock = vi.spyOn(globalThis, "fetch")
    fetchMock.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          code: 200,
          message: "ok",
          data: { content: [SAMPLE_ASSET], total: 1, page: 0, size: 20 },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      ),
    )

    const page = await listAssets({ assetType: "IMAGE", keyword: "banner" })
    expect(page.total).toBe(1)
    expect(String(fetchMock.mock.calls[0]?.[0])).toBe(
      "/api/base/assets?page=0&size=20&assetType=IMAGE&keyword=banner",
    )

    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ code: 200, message: "ok", data: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    )
    expect(await deleteAsset("AST-20261229-AAAA1111")).toBe(true)
    expect(String(fetchMock.mock.calls[1]?.[0])).toBe("/api/base/assets/AST-20261229-AAAA1111")
  })
})
