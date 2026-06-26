import { Badge } from "@/components/ui/badge"
import { SalesStatusLabels, type SalesStatus } from "@/lib/schemas/common"

const variantByStatus: Record<
  SalesStatus,
  "default" | "secondary" | "destructive" | "outline"
> = {
  DRAFT: "secondary",
  ON_SALE: "default",
  OFF_SALE: "outline",
  SUSPENDED: "destructive",
}

export function SalesStatusBadge({ status }: { status: SalesStatus }) {
  return <Badge variant={variantByStatus[status]}>{SalesStatusLabels[status]}</Badge>
}
