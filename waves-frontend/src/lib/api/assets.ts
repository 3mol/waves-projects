import { ApiError, apiDelete, apiGet, apiPostFormData } from "@/lib/api/client"
import {
  type AssetBizScope,
  type AssetType,
  type AssetVisibility,
  type MediaAsset,
  MediaAssetPageSchema,
  MediaAssetSchema,
  type StorageRuntimeInfo,
  StorageRuntimeInfoSchema,
} from "@/lib/schemas/asset"
import { ResponseDto } from "@/lib/schemas/common"
import { z } from "zod"

export interface ListAssetsParams {
  page?: number
  size?: number
  assetType?: AssetType
  bizScope?: AssetBizScope
  visibility?: AssetVisibility
  keyword?: string
}

export interface UploadAssetOptions {
  bizScope?: AssetBizScope
  visibility?: AssetVisibility
  tags?: string
}

export function listAssets(params: ListAssetsParams = {}) {
  const sp = new URLSearchParams()
  sp.set("page", String(params.page ?? 0))
  sp.set("size", String(params.size ?? 20))
  if (params.assetType) sp.set("assetType", params.assetType)
  if (params.bizScope) sp.set("bizScope", params.bizScope)
  if (params.visibility) sp.set("visibility", params.visibility)
  if (params.keyword?.trim()) sp.set("keyword", params.keyword.trim())
  return apiGet(`/base/assets?${sp.toString()}`, MediaAssetPageSchema)
}

export function getAsset(assetCode: string): Promise<MediaAsset> {
  return apiGet(`/base/assets/${encodeURIComponent(assetCode)}`, MediaAssetSchema)
}

export function getStorageRuntimeInfo(): Promise<StorageRuntimeInfo> {
  return apiGet("/base/assets/storage-info", StorageRuntimeInfoSchema)
}

export function deleteAsset(assetCode: string): Promise<boolean> {
  return apiDelete(`/base/assets/${encodeURIComponent(assetCode)}`, z.boolean())
}

export function uploadAsset(
  file: File,
  options: UploadAssetOptions = {},
  onProgress?: (percent: number) => void,
): Promise<MediaAsset> {
  const formData = new FormData()
  formData.append("file", file)
  formData.append("bizScope", options.bizScope ?? "GENERAL")
  formData.append("visibility", options.visibility ?? "PUBLIC")
  if (options.tags?.trim()) {
    formData.append("tags", options.tags.trim())
  }

  if (typeof XMLHttpRequest === "undefined" || !onProgress) {
    return apiPostFormData("/base/assets/upload", MediaAssetSchema, formData)
  }

  return new Promise<MediaAsset>((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open("POST", "/api/base/assets/upload", true)
    xhr.withCredentials = true
    xhr.setRequestHeader("X-Requested-With", "WavesUI")

    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable && event.total > 0) {
        onProgress(Math.min(100, Math.round((event.loaded / event.total) * 100)))
      }
    }

    xhr.onerror = () => {
      reject(new ApiError(-1, "文件上传失败：网络连接中断"))
    }

    xhr.onload = () => {
      let json: unknown
      try {
        json = JSON.parse(xhr.responseText)
      } catch {
        reject(new ApiError(xhr.status || -1, `上传失败（HTTP ${xhr.status}）`, xhr.status))
        return
      }
      const parsed = ResponseDto(MediaAssetSchema).safeParse(json)
      if (!parsed.success) {
        reject(new ApiError(-1, `响应结构不匹配契约：${parsed.error.message}`, xhr.status))
        return
      }
      if (parsed.data.code !== 200 || !parsed.data.data) {
        reject(new ApiError(parsed.data.code, parsed.data.message, xhr.status))
        return
      }
      onProgress(100)
      resolve(parsed.data.data)
    }

    xhr.send(formData)
  })
}
