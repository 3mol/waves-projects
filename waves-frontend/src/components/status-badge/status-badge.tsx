import { Badge } from "@/components/ui/badge"

type BadgeVariant = "default" | "secondary" | "destructive" | "outline"

const defaultVariants: Record<string, BadgeVariant> = {
  DRAFT: "secondary",
  CANCELLED: "destructive",
  EXCEPTION: "destructive",
  CLOSED: "outline",
  COMPLETED: "default",
}

export function StatusBadge({
  value,
  labelMap,
  variantMap,
}: {
  value: string
  labelMap: Record<string, string>
  variantMap?: Record<string, BadgeVariant>
}) {
  const label = labelMap[value] ?? value
  const variant = (variantMap ?? defaultVariants)[value] ?? "outline"
  return <Badge variant={variant}>{label}</Badge>
}
