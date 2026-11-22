import {
  getMultiPackageShipment,
  getMultiPackageShipmentStats,
  getShipment,
  getShipmentStats,
  listFreightTemplates,
  listLogisticsChannels,
  listMultiPackageShipments,
  listShipments,
} from "@/lib/api/logistics"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useShipmentList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["shipment", "list", statuses ?? []],
    fetcher: (page, size) => listShipments(page, size, statuses),
  })
}

export function useShipmentStats() {
  return useQuery({
    queryKey: ["shipment", "stats"],
    queryFn: () => getShipmentStats(),
  })
}

export function useShipment(code: string | undefined) {
  return useQuery({
    queryKey: ["shipment", "detail", code],
    queryFn: () => getShipment(code as string),
    enabled: !!code,
  })
}

export function useMultiPackageShipmentList(statuses?: string[]) {
  return usePagedQuery({
    queryKey: ["multi-package-shipment", "list", statuses ?? []],
    fetcher: (page, size) => listMultiPackageShipments(page, size, statuses),
  })
}

export function useMultiPackageShipmentStats() {
  return useQuery({
    queryKey: ["multi-package-shipment", "stats"],
    queryFn: () => getMultiPackageShipmentStats(),
  })
}

export function useMultiPackageShipment(code: string | undefined) {
  return useQuery({
    queryKey: ["multi-package-shipment", "detail", code],
    queryFn: () => getMultiPackageShipment(code as string),
    enabled: !!code,
  })
}

export function useLogisticsChannelList() {
  return usePagedQuery({
    queryKey: ["logistics-channel", "list"],
    fetcher: (page, size) => listLogisticsChannels(page, size),
  })
}

/** 弹窗/选择器拉取全量物流渠道选项，不受列表分页影响。 */
export function useLogisticsChannelOptions(enabled = true) {
  return useQuery({
    queryKey: ["logistics-channel", "options"],
    queryFn: () => listLogisticsChannels(0, 100),
    select: (p) => p.content,
    enabled,
  })
}

export function useFreightTemplateList() {
  return usePagedQuery({
    queryKey: ["freight-template", "list"],
    fetcher: (page, size) => listFreightTemplates(page, size),
  })
}
