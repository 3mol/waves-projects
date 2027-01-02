import { pageSchema } from "@/lib/schemas/common"
import { z } from "zod"

export const AssetTypeSchema = z.enum(["IMAGE", "VIDEO", "FILE"])
export type AssetType = z.infer<typeof AssetTypeSchema>

export const AssetTypeLabels: Record<AssetType, string> = {
  IMAGE: "图片",
  VIDEO: "视频",
  FILE: "文件",
}

export const AssetVisibilitySchema = z.enum(["PUBLIC", "PRIVATE"])
export type AssetVisibility = z.infer<typeof AssetVisibilitySchema>

export const AssetVisibilityLabels: Record<AssetVisibility, string> = {
  PUBLIC: "公开",
  PRIVATE: "私有",
}

export const AssetBizScopeSchema = z.enum(["GOODS", "GENERAL", "TASK"])
export type AssetBizScope = z.infer<typeof AssetBizScopeSchema>

export const AssetBizScopeLabels: Record<AssetBizScope, string> = {
  GOODS: "商品",
  GENERAL: "通用",
  TASK: "任务",
}

export const MediaAssetSchema = z
  .object({
    id: z.number(),
    assetCode: z.string(),
    originalName: z.string(),
    assetType: AssetTypeSchema,
    bizScope: AssetBizScopeSchema,
    visibility: AssetVisibilitySchema,
    storageProvider: z.string(),
    bucket: z.string(),
    objectKey: z.string(),
    contentType: z.string(),
    sizeBytes: z.number(),
    sha256: z.string().nullable(),
    tags: z.string(),
    createdBy: z.string(),
    createdAt: z.string(),
    accessPath: z.string(),
    accessUrl: z.string(),
    updatedAt: z.string(),
  })
  .strict()
export type MediaAsset = z.infer<typeof MediaAssetSchema>

export const MediaAssetPageSchema = pageSchema(MediaAssetSchema)

export const StorageRuntimeInfoSchema = z
  .object({
    provider: z.string(),
    uploadMode: z.string(),
    maxImageSizeBytes: z.number(),
    maxVideoSizeBytes: z.number(),
    maxFileSizeBytes: z.number(),
    publicBaseUrlConfigured: z.boolean(),
  })
  .strict()
export type StorageRuntimeInfo = z.infer<typeof StorageRuntimeInfoSchema>

export const PresignUploadResponseSchema = z
  .object({
    assetCode: z.string(),
    uploadUrl: z.string(),
    method: z.string(),
    headers: z.record(z.string(), z.string()),
    expiresAtEpochSeconds: z.number(),
  })
  .strict()
export type PresignUploadResponse = z.infer<typeof PresignUploadResponseSchema>

const IMAGE_EXTENSIONS = new Set(["jpg", "jpeg", "png", "webp", "gif"])
const VIDEO_EXTENSIONS = new Set(["mp4", "webm", "mov"])
const FILE_EXTENSIONS = new Set(["pdf", "xlsx", "xls", "csv", "docx", "txt", "zip"])

const DEFAULT_MAX_IMAGE_BYTES = 20 * 1024 * 1024
const DEFAULT_MAX_FILE_BYTES = 100 * 1024 * 1024
const DEFAULT_MAX_VIDEO_BYTES = 256 * 1024 * 1024

export function formatFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) return "0 B"
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

export function resolveAbsoluteAssetUrl(
  asset: Pick<MediaAsset, "accessPath" | "accessUrl">,
  origin?: string,
): string {
  const candidate = asset.accessUrl.trim()
  if (/^https?:\/\//i.test(candidate)) {
    return candidate
  }
  const path = asset.accessPath.trim()
  if (/^https?:\/\//i.test(path)) {
    return path
  }
  const base =
    origin?.trim().replace(/\/+$/, "") ||
    (typeof window !== "undefined" ? window.location.origin.replace(/\/+$/, "") : "")
  return base ? `${base}${path.startsWith("/") ? path : `/${path}`}` : path
}

export function splitImageUrlList(raw: string): string[] {
  return raw
    .split(",")
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
}

export function joinImageUrlList(urls: string[]): string {
  return urls
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
    .join(", ")
}

export function validateAssetFile(
  file: Pick<File, "name" | "size">,
  runtimeInfo?: Pick<
    StorageRuntimeInfo,
    "maxImageSizeBytes" | "maxVideoSizeBytes" | "maxFileSizeBytes"
  >,
): string | null {
  const dot = file.name.lastIndexOf(".")
  const ext = dot >= 0 ? file.name.slice(dot + 1).toLowerCase() : ""
  if (!ext) {
    return `文件缺少扩展名：${file.name}`
  }
  if (file.size <= 0) {
    return `文件内容为空：${file.name}`
  }

  let limit: number
  let label: string
  if (IMAGE_EXTENSIONS.has(ext)) {
    limit = runtimeInfo?.maxImageSizeBytes ?? DEFAULT_MAX_IMAGE_BYTES
    label = "图片"
  } else if (VIDEO_EXTENSIONS.has(ext)) {
    limit = runtimeInfo?.maxVideoSizeBytes ?? DEFAULT_MAX_VIDEO_BYTES
    label = "视频"
  } else if (FILE_EXTENSIONS.has(ext)) {
    limit = runtimeInfo?.maxFileSizeBytes ?? DEFAULT_MAX_FILE_BYTES
    label = "文件"
  } else {
    return `不支持的文件格式：.${ext}`
  }

  if (file.size > limit) {
    return `${label} ${file.name} 超过大小上限（最大 ${formatFileSize(limit)}）`
  }
  return null
}
