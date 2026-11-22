import { B2Badge } from "@/features/common/b2"
import { type TaskStatus, TaskStatusLabels } from "@/lib/schemas/task"

export function TaskStatusBadge({ status }: { status: TaskStatus }) {
  return <B2Badge status={status} labels={TaskStatusLabels} />
}
