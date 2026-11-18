import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import { ProgressRowsTable } from "@/features/tasks/import-rows-table"
import { Button } from "@/components/ui/button"
import { Progress } from "@/components/ui/progress"
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import { useTaskList, useTaskRows, useTemplate } from "@/lib/queries/use-task"
import type { TaskResponse } from "@/lib/schemas/task"
import { ChevronUpIcon, ListChecksIcon, Loader2Icon } from "lucide-react"
import { useState } from "react"

/** 前端终态判定（与后端 Task.isTerminal 对齐）。 */
function isTerminal(status: string): boolean {
  return ["SUCCESS", "FAILED", "PARTIAL_SUCCESS", "CANCELLED"].includes(status)
}

/**
 * 全局导入进度 Dock（挂载于 _authed 布局，右下角）：
 * 聚合所有进行中的导入任务（多任务并行），折叠条为迷你进度；
 * 点击展开 Sheet 查看任务列表与单任务行级明细。任务全部终态后自动消失。
 */
export function ImportProgressDock() {
  const [open, setOpen] = useState(false)
  const [selected, setSelected] = useState<string | null>(null)
  // 与 ImportDialog 乐观预插同一个 query key，发起导入后 Dock 立即出现「等待调度」
  const taskList = useTaskList()
  const active = (taskList.data ?? []).filter(
    (t) => t.category === "IMPORT" && !isTerminal(t.status),
  )

  if (active.length === 0) return null

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="bg-background fixed right-4 bottom-4 z-40 flex items-center gap-3 rounded-lg border px-4 py-3 shadow-lg transition-transform hover:scale-[1.02]"
      >
        <ListChecksIcon className="size-5 text-primary" />
        <span className="text-sm font-medium">
          {active.length} 个导入任务进行中
        </span>
        <span className="flex items-center gap-1">
          {active.slice(0, 3).map((t) => (
            <MiniProgress key={t.taskCode} task={t} />
          ))}
        </span>
        <ChevronUpIcon className="text-muted-foreground size-4" />
      </button>

      <Sheet open={open} onOpenChange={setOpen}>
        <SheetContent className="p-0">
          <SheetHeader>
            <SheetTitle>导入任务</SheetTitle>
            <SheetDescription>
              进行中任务实时跟踪；点击任务查看逐行预检查与导入状态
            </SheetDescription>
          </SheetHeader>
          <div className="flex-1 space-y-3 overflow-y-auto p-4">
            {active.map((t) =>
              selected === t.taskCode ? (
                <TaskRowsPanel key={t.taskCode} task={t} onBack={() => setSelected(null)} />
              ) : (
                <TaskListItem
                  key={t.taskCode}
                  task={t}
                  onClick={() => setSelected(t.taskCode)}
                />
              ),
            )}
          </div>
        </SheetContent>
      </Sheet>
    </>
  )
}

function MiniProgress({ task }: { task: TaskResponse }) {
  const queued = task.totalRows === 0
  const percent = task.totalRows > 0 ? (task.processedRows / task.totalRows) * 100 : 0
  return (
    <span className="flex w-24 items-center gap-1.5" title={task.taskCode}>
      {queued ? (
        <Loader2Icon className="text-muted-foreground size-3.5 animate-spin" />
      ) : (
        <Progress value={percent} className="h-1.5 w-16" />
      )}
      {queued ? (
        <span className="text-muted-foreground text-xs">等待调度</span>
      ) : (
        <span className="text-muted-foreground text-xs">
          {task.processedRows}/{task.totalRows}
        </span>
      )}
    </span>
  )
}

function TaskListItem({ task, onClick }: { task: TaskResponse; onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="hover:bg-accent/50 flex w-full items-center gap-3 rounded-md border px-3 py-2.5 text-left"
    >
      <div className="min-w-0 flex-1 space-y-1.5">
        <div className="flex items-center gap-2">
          <span className="font-mono text-xs">{task.taskCode}</span>
          <span className="text-muted-foreground truncate text-xs">{task.type}</span>
        </div>
        <div className="flex items-center gap-2">
          {task.status === "PENDING" && task.totalRows === 0 ? (
            <span className="text-muted-foreground flex items-center gap-1 text-xs">
              <Loader2Icon className="size-3 animate-spin" /> 等待调度
            </span>
          ) : (
            <>
              <Progress
                value={
                  task.totalRows > 0 ? (task.processedRows / task.totalRows) * 100 : 0
                }
                className="h-1.5 flex-1"
              />
              <span className="text-muted-foreground text-xs">
                {task.processedRows}/{task.totalRows}
                {task.failedRows > 0 ? `（失败 ${task.failedRows}）` : ""}
              </span>
            </>
          )}
        </div>
      </div>
      <TaskStatusBadge status={task.status} />
    </button>
  )
}

/** 单任务行级明细：展开的任务轮询 rows（终态自动停）。 */
function TaskRowsPanel({ task, onBack }: { task: TaskResponse; onBack: () => void }) {
  const template = useTemplate(task.type)
  const taskNotTerminal = ["PENDING", "RUNNING"].includes(task.status)
  const rows = useTaskRows(task.taskCode, taskNotTerminal)
  const blockedByPrecheck = !!task.errorMessage?.includes("预检查未过")

  return (
    <div className="space-y-2 rounded-md border p-3">
      <div className="flex items-center gap-2">
        <Button variant="ghost" size="sm" onClick={onBack}>
          返回列表
        </Button>
        <TaskStatusBadge status={task.status} />
        <span className="font-mono text-xs">{task.taskCode}</span>
      </div>
      {template.data ? (
        <ProgressRowsTable
          columns={template.data.columns}
          rows={rows.data ?? []}
          blockedByPrecheck={blockedByPrecheck}
        />
      ) : (
        <p className="text-muted-foreground text-sm">模板加载中…</p>
      )}
    </div>
  )
}
