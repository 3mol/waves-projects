import {
  getTask,
  getTaskRows,
  getTemplate,
  listTasks,
  listTemplates,
  searchDatasource,
} from "@/lib/api/task"
import type { TaskCategory, TaskStatus, TemplateColumn } from "@/lib/schemas/task"
import { useQuery, useQueryClient } from "@tanstack/react-query"
import { useMutation } from "@tanstack/react-query"

export function useTemplateList(enabled = true) {
  return useQuery({
    queryKey: ["task", "templates"],
    queryFn: listTemplates,
    enabled,
  })
}

export function useTemplate(type: string | undefined) {
  return useQuery({
    queryKey: ["task", "template", type],
    queryFn: () => getTemplate(type as string),
    enabled: !!type,
  })
}

export function useTaskList(category?: TaskCategory, status?: TaskStatus, enabled = true) {
  return useQuery({
    queryKey: status
      ? ["task", "list", category ?? "ALL", status]
      : ["task", "list", category ?? "ALL"],
    queryFn: () => listTasks(category, status),
    enabled,
    // 有非终态任务时轮询，让进度条动起来
    refetchInterval: (query) =>
      query.state.data?.some((t) => t.status === "PENDING" || t.status === "RUNNING")
        ? 2000
        : false,
  })
}

export function useTask(taskCode: string | undefined) {
  return useQuery({
    queryKey: ["task", "detail", taskCode],
    queryFn: () => getTask(taskCode as string),
    enabled: !!taskCode,
    refetchInterval: (query) =>
      query.state.data?.status === "PENDING" || query.state.data?.status === "RUNNING"
        ? 1500
        : false,
  })
}

/**
 * 行级明细轮询（导入对话框只读进度 / Dock 单任务展开）：
 * 仅视图活跃（active）时启用；任务终态后由调用方置 active=false 停止轮询。
 */
export function useTaskRows(taskCode: string | undefined, active: boolean) {
  return useQuery({
    queryKey: ["task", "rows", taskCode],
    queryFn: () => getTaskRows(taskCode as string),
    enabled: !!taskCode && active,
    refetchInterval: (query) => (query.state.data ? 1500 : false),
  })
}

/** 数据源下拉搜索：DICT 列输入关键字时按 dataSource path 搜索。 */
export function useDatasourceSearch(column: TemplateColumn | undefined, keyword: string) {
  return useQuery({
    queryKey: ["task", "datasource", column?.dataSource, keyword],
    queryFn: () => searchDatasource(column?.dataSource as string, keyword),
    enabled: !!column?.dataSource && keyword.trim().length > 0,
    staleTime: 30_000,
  })
}

export function useInvalidateTasks() {
  const queryClient = useQueryClient()
  return () => queryClient.invalidateQueries({ queryKey: ["task"] })
}

export function useCreateTaskMutation() {
  const invalidate = useInvalidateTasks()
  return useMutation({ onSuccess: invalidate })
}
