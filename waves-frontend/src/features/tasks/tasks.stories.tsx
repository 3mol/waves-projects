import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table"
import { DatasourceCombobox } from "@/features/tasks/datasource-combobox"
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { TaskStatusBadge } from "@/features/tasks/task-status-badge"
import type { TemplateColumn } from "@/lib/schemas/task"
import type { Meta, StoryObj } from "@storybook/react"
import { useState } from "react"

/**
 * 任务中心集成组件的调试台：模板驱动的导入（文件 + 表格录入 + 下拉搜索）、
 * 导出、任务状态。数据来自 .storybook/preview.tsx 的 fetch mock，
 * 不依赖后端即可调试；STORYBOOK_REAL_API=1 可切真实接口。
 */

const meta = {
  title: "Tasks/ImportDialog",
  component: ImportDialog,
} satisfies Meta<typeof ImportDialog>

export default meta
type Story = StoryObj<typeof meta>

export const 文件导入: Story = {
  args: { open: true, onOpenChange: () => {}, defaultType: "importer.goods.sku" },
}

export const 表格录入: Story = {
  args: { open: true, onOpenChange: () => {}, defaultType: "importer.goods.sku" },
  parameters: {
    docs: {
      description: {
        story:
          "切到「表格录入」页签：spuCode 列为远程搜索下拉（/api/task/datasource），status 列为 enum 本地下拉。",
      },
    },
  },
}

const column: TemplateColumn = {
  order: 3,
  header: "spuCode",
  required: true,
  dataType: "DICT",
  example: "SPU-001",
  dataSource: "/api/spu",
  enumValues: null,
}

const enumColumn: TemplateColumn = {
  order: 5,
  header: "status",
  required: true,
  dataType: "DICT",
  example: "ON_SALE",
  dataSource: "",
  enumValues: [
    { code: "ON_SALE", name: "ON_SALE" },
    { code: "OFF_SALE", name: "OFF_SALE" },
  ],
}

function ComboboxDemo() {
  const [remoteValue, setRemoteValue] = useState("")
  const [enumValue, setEnumValue] = useState("ON_SALE")
  return (
    <Card className="max-w-md">
      <CardHeader>
        <CardTitle>数据源下拉</CardTitle>
      </CardHeader>
      <CardContent className="space-y-4">
        <div className="space-y-1">
          <p className="text-sm text-muted-foreground">
            远程搜索（dataSource path，输入关键字触发）
          </p>
          <DatasourceCombobox column={column} value={remoteValue} onChange={setRemoteValue} />
        </div>
        <div className="space-y-1">
          <p className="text-sm text-muted-foreground">enum 本地下拉</p>
          <DatasourceCombobox column={enumColumn} value={enumValue} onChange={setEnumValue} />
        </div>
      </CardContent>
    </Card>
  )
}

export const ComboboxStory = () => <ComboboxDemo />
ComboboxStory.storyName = "数据源下拉"

export const ExportDialogStory = () => (
  <ExportDialog open onOpenChange={() => {}} defaultType="importer.goods.sku" />
)
ExportDialogStory.storyName = "导出对话框"

function StatusDemo() {
  const statuses = [
    "PENDING",
    "RUNNING",
    "SUCCESS",
    "PARTIAL_SUCCESS",
    "FAILED",
    "CANCELLED",
  ] as const
  return (
    <Card className="max-w-md">
      <CardHeader>
        <CardTitle>任务状态徽标</CardTitle>
      </CardHeader>
      <CardContent>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>状态</TableHead>
              <TableHead>展示</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {statuses.map((s) => (
              <TableRow key={s}>
                <TableCell className="font-mono text-xs">{s}</TableCell>
                <TableCell>
                  <TaskStatusBadge status={s} />
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </CardContent>
    </Card>
  )
}

export const StatusBadgeStory = () => <StatusDemo />
StatusBadgeStory.storyName = "任务状态徽标"

// ---- 预检查与进度（新链路：mock 数据见 preview.tsx 的 TASKS/ROWS） ----

import { ImportProgressDock } from "@/features/tasks/import-progress-dock"
import { ProgressRowsTable } from "@/features/tasks/import-rows-table"
import { useTaskRows, useTemplate } from "@/lib/queries/use-task"

/** Dock story：preview mock 的任务列表里有 1 个 RUNNING IMPORT 任务驱动折叠条。 */
export const DockDemo = () => (
  <div className="bg-muted/40 h-screen">
    <ImportProgressDock />
  </div>
)
DockDemo.storyName = "进度 Dock"

/** 行级明细表 story：mock TASK-0001（部分成功：2 成功 / 1 失败 / 1 预检查跳过）。 */
export const RowsDemo = () => {
  const template = useTemplate("importer.goods.sku")
  const rows = useTaskRows("TASK-20261118-0001", true)
  return (
    <div className="p-4">
      {template.data ? (
        <ProgressRowsTable
          columns={template.data.columns}
          rows={rows.data ?? []}
          blockedByPrecheck={false}
        />
      ) : (
        <p>加载中…</p>
      )}
    </div>
  )
}
RowsDemo.storyName = "行级进度明细"
