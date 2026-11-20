import { DataTable } from "@/components/data-table/data-table"
import { Field } from "@/components/form/field"
import { StatusBadge } from "@/components/status-badge/status-badge"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card"
import { EditDialog } from "@/features/common/edit-dialog"
import { QuotaImportDialog } from "@/features/transfers/quota-import-dialog"
import { createTransferPlan } from "@/lib/api/transfer"
import { useTransferPlanList } from "@/lib/queries/use-transfer"
import { TransferPlanStatusLabels } from "@/lib/schemas/common"
import type { TransferPlanResponse } from "@/lib/schemas/transfer"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import type { ColumnDef } from "@tanstack/react-table"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/transfers/transfer-plans/")({
  component: TransferPlanListPage,
})

function TransferPlanListPage() {
  const { content, total, pagination, isLoading, error } = useTransferPlanList()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const [createOpen, setCreateOpen] = useState(false)
  const [quotaImportOpen, setQuotaImportOpen] = useState(false)

  async function handleCreate(values: Record<string, unknown>) {
    await createTransferPlan({
      transferPlanCode: String(values.transferPlanCode),
      remark: values.remark ? String(values.remark) : undefined,
    })
    toast.success("调拨计划已创建（草稿）")
    await queryClient.invalidateQueries({ queryKey: ["transfer-plan"] })
  }

  const columns: ColumnDef<TransferPlanResponse>[] = [
    {
      accessorKey: "transferPlanCode",
      header: "计划编码",
      cell: ({ row }) => <span className="font-mono">{row.original.transferPlanCode}</span>,
    },
    {
      accessorKey: "status",
      header: "状态",
      cell: ({ row }) => (
        <StatusBadge value={row.original.status} labelMap={TransferPlanStatusLabels} />
      ),
    },
    {
      id: "batches",
      header: "额度批次数",
      cell: ({ row }) => `${row.original.batches.length} 批`,
    },
    {
      accessorKey: "remark",
      header: "备注",
      cell: ({ row }) => row.original.remark || "—",
    },
  ]

  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between">
        <CardTitle>调拨计划（{total} 条）</CardTitle>
        <div className="flex gap-2">
          <Button size="sm" variant="outline" onClick={() => setQuotaImportOpen(true)}>
            导入额度
          </Button>
          <Button size="sm" onClick={() => setCreateOpen(true)}>
            新建计划
          </Button>
        </div>
      </CardHeader>
      <CardContent>
        <DataTable
          columns={columns}
          data={content}
          isLoading={isLoading}
          error={error as Error | null}
          skeletonCols={4}
          pagination={pagination}
          onRowClick={(row) =>
            navigate({
              to: "/transfers/transfer-plans/$code",
              params: { code: row.transferPlanCode },
            })
          }
        />
      </CardContent>

      <EditDialog
        open={createOpen}
        onOpenChange={setCreateOpen}
        title="新建调拨计划"
        description="创建后为草稿态，导入额度批次并提交后才可被调拨单确认占用"
        defaultValues={{}}
        fields={[
          {
            name: "transferPlanCode",
            label: "计划编码",
            required: true,
            placeholder: "TP-2026-001",
          },
          { name: "remark", label: "备注" },
        ]}
        submitLabel="创建"
        onSubmit={handleCreate}
        renderField={(f, value, onChange) => (
          <Field
            key={f.name}
            id={f.name}
            label={f.label}
            required={f.required}
            value={value}
            onChange={onChange}
            type={f.type === "number" ? "number" : "text"}
            placeholder={f.placeholder}
          />
        )}
      />

      <QuotaImportDialog open={quotaImportOpen} onOpenChange={setQuotaImportOpen} />
    </Card>
  )
}
