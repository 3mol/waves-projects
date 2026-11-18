import { Badge } from "@/components/ui/badge"
import type { TaskStatus } from "@/lib/schemas/task"

const variants: Record<TaskStatus, "secondary" | "default" | "destructive" | "outline"> = {
  PENDING: "secondary",
  RUNNING: "default",
  SUCCESS: "default",
  FAILED: "destructive",
  PARTIAL_SUCCESS: "destructive",
  CANCELLED: "outline",
}

export function TaskStatusBadge({ status }: { status: TaskStatus }) {
  const labels: Record<TaskStatus, string> = {
    PENDING: "等待中",
    RUNNING: "执行中",
    SUCCESS: "成功",
    FAILED: "失败",
    PARTIAL_SUCCESS: "部分成功",
    CANCELLED: "已取消",
  }
  return <Badge variant={variants[status]}>{labels[status]}</Badge>
}
