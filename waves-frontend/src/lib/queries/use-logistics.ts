import { useQuery } from "@tanstack/react-query"
import {
  getShipment,
  listShipments,
  listLogisticsChannels,
  listFreightTemplates,
} from "@/lib/api/logistics"

export function useShipmentList() {
  return useQuery({
    queryKey: ["shipment", "list"],
    queryFn: listShipments,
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
  return useQuery({
    queryKey: ["logistics-channel", "list"],
    queryFn: listLogisticsChannels,
  })
}

export function useFreightTemplateList() {
  return useQuery({
    queryKey: ["freight-template", "list"],
    queryFn: listFreightTemplates,
  })
}
