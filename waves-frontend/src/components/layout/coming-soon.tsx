import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"

export function ComingSoon({
  title,
  description = "本模块将在后续阶段实现，详见 docs/frontend-architecture-design.md 的 P1 实施计划。",
}: {
  title: string
  description?: string
}) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>{title}</CardTitle>
      </CardHeader>
      <CardContent>
        <p className="text-muted-foreground text-sm">{description}</p>
      </CardContent>
    </Card>
  )
}
