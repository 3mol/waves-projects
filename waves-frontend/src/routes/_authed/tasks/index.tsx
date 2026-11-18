import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { cancelTask, deleteTask, taskResultUrl } from "@/lib/api/task"
import { useTaskList } from "@/lib/queries/use-task"
import { type TaskCategory, TaskCategoryLabels } from "@/lib/schemas/task"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { DownloadIcon, Trash2Icon, XIcon } from "lucide-react"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/tasks/")({
  component: TaskCenterPage,
})

function TaskCenterPage() {
  const [category, setCategory] = useState<TaskCategory>()
  const { data, isLoading, error } = useTaskList(category)
  const [importOpen, setImportOpen] = useState(false)
  const [exportOpen, setExportOpen] = useState(false)
  const queryClient = useQueryClient()

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: ["task"] })
  }

  async function onCancel(taskCode: string) {
    try {
      await cancelTask(taskCode)
      toast.success(`任务 ${taskCode} 已取消`)
      await refresh()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "取消失败")
    }
  }

  async function onDelete(taskCode: string) {
    try {
      await deleteTask(taskCode)
      toast.success(`任务 ${taskCode} 已删除`)
      await refresh()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "删除失败")
    }
  }

  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between">
        <CardTitle>任务中心</CardTitle>
        <div className="flex items-center gap-2">
          <select
            value={category ?? ""}
            onChange={(e) => setCategory((e.target.value || undefined) as TaskCategory | undefined)}
            className="border-input bg-background h-9 rounded-md border px-3 text-sm"
          >
            <option value="">全部类型</option>
            <option value="IMPORT">导入</option>
            <option value="EXPORT">导出</option>
            <option value="BACKGROUND">后台任务</option>
          </select>
          <Button size="sm" variant="outline" onClick={() => setImportOpen(true)}>
            导入
          </Button>
          <Button size="sm" variant="outline" onClick={() => setExportOpen(true)}>
            导出
          </Button>
        </div>
      </CardHeader>
      <CardContent>
        {isLoading ? (
          <p className="text-sm text-muted-foreground">加载中…</p>
        ) : error ? (
          <p className="text-destructive text-sm">
            {error instanceof Error ? error.message : "加载失败（需启动 waves-task:8091）"}
          </p>
        ) : (data ?? []).length === 0 ? (
          <p className="text-sm text-muted-foreground">暂无任务。</p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>任务编码</TableHead>
                <TableHead>类型</TableHead>
                <TableHead>模板</TableHead>
                <TableHead>状态</TableHead>
                <TableHead>进度</TableHead>
                <TableHead>失败行</TableHead>
                <TableHead>开始时间</TableHead>
                <TableHead>结束时间</TableHead>
                <TableHead>错误信息</TableHead>
                <TableHead className="w-28" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {(data ?? []).map((t) => (
                <TableRow key={t.taskCode}>
                  <TableCell className="font-mono">{t.taskCode}</TableCell>
                  <TableCell>{TaskCategoryLabels[t.category]}</TableCell>
                  <TableCell className="font-mono text-xs">{t.type}</TableCell>
                  <TableCell>
                    <TaskStatusBadge status={t.status} />
                  </TableCell>
                  <TableCell>
                    {t.totalRows > 0 ? `${t.processedRows}/${t.totalRows}` : "-"}
                  </TableCell>
                  <TableCell>{t.failedRows > 0 ? t.failedRows : "-"}</TableCell>
                  <TableCell>{t.startedAt ? formatDateTime(t.startedAt) : "-"}</TableCell>
                  <TableCell>{t.finishedAt ? formatDateTime(t.finishedAt) : "-"}</TableCell>
                  <TableCell className="max-w-48 truncate text-xs" title={t.errorMessage ?? ""}>
                    {t.errorMessage ?? "-"}
                  </TableCell>
                  <TableCell>
                    <div className="flex gap-1">
                      {t.outputFileUrl ? (
                        <Button variant="ghost" size="icon" asChild title="下载结果">
                          <a href={taskResultUrl(t.taskCode)} download>
                            <DownloadIcon className="size-4" />
                          </a>
                        </Button>
                      ) : null}
                      {(t.status === "PENDING" || t.status === "RUNNING") &&
                      t.category !== "BACKGROUND" ? (
                        <Button
                          variant="ghost"
                          size="icon"
                          title="取消"
                          onClick={() => onCancel(t.taskCode)}
                        >
                          <XIcon className="size-4" />
                        </Button>
                      ) : null}
                      {t.status !== "PENDING" && t.status !== "RUNNING" ? (
                        <Button
                          variant="ghost"
                          size="icon"
                          title="删除"
                          onClick={() => onDelete(t.taskCode)}
                        >
                          <Trash2Icon className="size-4" />
                        </Button>
                      ) : null}
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </CardContent>
      <ImportDialog open={importOpen} onOpenChange={setImportOpen} />
      <ExportDialog open={exportOpen} onOpenChange={setExportOpen} />
    </Card>
  )
}
