import {
  getShipment,
  listFreightTemplates,
  listLogisticsChannels,
  listShipments,
} from "@/lib/api/logistics"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import { useQuery } from "@tanstack/react-query"

export function useShipmentList() {
  return usePagedQuery({
    queryKey: "shipment",
    fetcher: (page, size) => listShipments(page, size),
  })
}

export function useShipment(code: string | undefined) {
  return useQuery({
    queryKey: ["shipment", "detail", code],
    queryFn: () => getShipment(code as string),
    enabled: !!code,
  })
}

export function useLogisticsChannelList() {
  return usePagedQuery({
    queryKey: "logistics-channel",
    fetcher: (page, size) => listLogisticsChannels(page, size),
  })
}

export function useFreightTemplateList() {
  return usePagedQuery({
    queryKey: "freight-template",
    fetcher: (page, size) => listFreightTemplates(page, size),
  })
}
