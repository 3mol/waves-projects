import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { createExportTask } from "@/lib/api/task"
import { useTemplateList } from "@/lib/queries/use-task"
import { useQueryClient } from "@tanstack/react-query"
import { Loader2Icon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

/** 导出对话框：选择模板 → 创建异步导出任务（复用既有 list 接口），在任务中心下载产物。 */
export function ExportDialog({
  open,
  onOpenChange,
  defaultType,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  defaultType?: string
}) {
  const [type, setType] = useState(defaultType ?? "")
  const [submitting, setSubmitting] = useState(false)
  const templates = useTemplateList(open)
  const queryClient = useQueryClient()

  async function submit() {
    if (!type) return
    setSubmitting(true)
    try {
      const task = await createExportTask(type)
      toast.success(`导出任务已创建：${task.taskCode}，完成后可在任务中心下载`)
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["task"] })
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "创建导出任务失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>导出</DialogTitle>
          <DialogDescription>按模板导出为异步任务，完成后在任务中心下载 xlsx。</DialogDescription>
        </DialogHeader>
        <div className="flex items-center gap-2">
          <select
            value={type}
            onChange={(e) => setType(e.target.value)}
            className="border-input bg-background h-9 flex-1 rounded-md border px-3 text-sm"
          >
            <option value="">选择模板…</option>
            {(templates.data ?? []).map((t) => (
              <option key={t.type} value={t.type}>
                {t.name}（{t.type}）
              </option>
            ))}
          </select>
          <Button size="sm" onClick={submit} disabled={!type || submitting}>
            {submitting ? <Loader2Icon className="mr-2 size-4 animate-spin" /> : null}
            开始导出
          </Button>
        </div>
      </DialogContent>
    </Dialog>
  )
}
