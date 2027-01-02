import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { CategoryDialog } from "@/features/goods/category-dialog"
import { useCategoryList } from "@/lib/queries/use-goods"
import type { CategoryResponse } from "@/lib/schemas/goods"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"

export const Route = createFileRoute("/_authed/goods/categories/")({
  component: CategoryListPage,
})

function CategoryListPage() {
  const { content, pagination, isLoading, error } = useCategoryList()
  const [dialogOpen, setDialogOpen] = useState(false)
  const [editTarget, setEditTarget] = useState<CategoryResponse | null>(null)

  function openCreate() {
    setEditTarget(null)
    setDialogOpen(true)
  }

  function openEdit(c: CategoryResponse) {
    setEditTarget(c)
    setDialogOpen(true)
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="类目"
        actions={
          <PermissionGate permission="goods:category:write">
            <Button size="sm" className="rounded-lg" onClick={openCreate}>
              新建类目
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<CategoryResponse>
        columns={[
          {
            key: "code",
            header: "分类编码",
            cell: (c) => <span className="font-mono text-xs">{c.code}</span>,
          },
          {
            key: "name",
            header: "分类名称",
            cell: (c) => <span className="font-medium">{c.name}</span>,
          },
          auditTimeColumn<CategoryResponse>(),
          {
            key: "actions",
            header: "",
            className: "text-right w-20",
            cell: (c) => (
              <Button
                variant="ghost"
                size="sm"
                className="h-7 rounded-md px-2 text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  openEdit(c)
                }}
              >
                编辑
              </Button>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(c) => c.code}
        emptyText="暂无类目"
      />

      <CategoryDialog open={dialogOpen} onOpenChange={setDialogOpen} initial={editTarget} />
    </div>
  )
}
