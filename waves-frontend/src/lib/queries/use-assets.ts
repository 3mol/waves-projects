import {
  type ListAssetsParams,
  type UploadAssetOptions,
  deleteAsset,
  getStorageRuntimeInfo,
  listAssets,
  uploadAsset,
} from "@/lib/api/assets"
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query"

export function useAssets(params: ListAssetsParams) {
  return useQuery({
    queryKey: ["base-assets", params],
    queryFn: () => listAssets(params),
    placeholderData: keepPreviousData,
  })
}

export function useStorageRuntimeInfo() {
  return useQuery({
    queryKey: ["base-assets", "storage-info"],
    queryFn: () => getStorageRuntimeInfo(),
    staleTime: 60_000,
  })
}

export function useUploadAsset() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (vars: {
      file: File
      options?: UploadAssetOptions
      onProgress?: (percent: number) => void
    }) => uploadAsset(vars.file, vars.options, vars.onProgress),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ["base-assets"] })
    },
  })
}

export function useDeleteAsset() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (assetCode: string) => deleteAsset(assetCode),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ["base-assets"] })
    },
  })
}
