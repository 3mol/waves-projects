import { useQuery } from "@tanstack/react-query"
import { getShipment, listShipments } from "@/lib/api/logistics"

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
