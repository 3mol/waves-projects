import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table } from "@/features/common/b2"
import { GoodsThumbnail } from "@/features/goods/goods-image-gallery"
import { SpuDialog } from "@/features/goods/spu-dialog"
import { ApiError } from "@/lib/api/client"
import { createSpu, updateSpuByCode, updateSpuStatus } from "@/lib/api/goods"
import {
  useAttributeDefOptions,
  useAttributeGroupOptions,
  useCategoryOptions,
  useSpuList,
} from "@/lib/queries/use-goods"
import type { SpuResponse } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/spus/")({
  component: SpuListPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function SpuListPage() {
  const { content, pagination, isLoading, error } = useSpuList()
  const { data: categories } = useCategoryOptions()
  const { data: attributeGroups } = useAttributeGroupOptions()
  const { data: attributeDefs } = useAttributeDefOptions()
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [editTarget, setEditTarget] = useState<SpuResponse | null>(null)
  const [createOpen, setCreateOpen] = useState(false)
  const [togglingId, setTogglingId] = useState<number | null>(null)

  const categoryOptions = useMemo(
    () => (categories ?? []).map((c) => ({ value: c.code, label: c.name })),
    [categories],
  )
  const attributeGroupOptions = useMemo(
    () => (attributeGroups ?? []).map((g) => ({ value: g.groupCode, label: g.name })),
    [attributeGroups],
  )
  const attributeDefOptions = useMemo(
    () => (attributeDefs ?? []).map((a) => ({ value: a.code, label: a.name })),
    [attributeDefs],
  )

  const editDefaults = useMemo(
    () =>
      editTarget
        ? {
            spuCode: editTarget.spuCode,
            name: editTarget.name,
            description: editTarget.description,
            categoryCode: editTarget.categoryCode,
            brand: editTarget.brand,
            images: editTarget.images,
            attributeGroupCodes: editTarget.attributeGroupCodes,
            extraAttributeCodes: editTarget.extraAttributeCodes,
          }
        : undefined,
    [editTarget],
  )

  async function handleCreate(v: {
    spuCode: string
    name: string
    description: string
    categoryCode: string
    brand: string
    images: string
    attributeGroupCodes: string[]
    extraAttributeCodes: string[]
  }) {
    await createSpu(v)
    toast.success("SPU 已创建")
    await queryClient.invalidateQueries({ queryKey: ["spu"] })
  }

  async function handleUpdate(v: {
    spuCode: string
    name: string
    description: string
    categoryCode: string
    brand: string
    images: string
    attributeGroupCodes: string[]
    extraAttributeCodes: string[]
  }) {
    if (!editTarget) return
    await updateSpuByCode(editTarget.spuCode, {
      name: v.name,
      description: v.description,
      categoryCode: v.categoryCode,
      brand: v.brand,
      images: v.images,
      attributeGroupCodes: v.attributeGroupCodes,
      extraAttributeCodes: v.extraAttributeCodes,
    })
    toast.success(`SPU ${editTarget.spuCode} 已更新`)
    setEditTarget(null)
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["spu"] }),
      queryClient.invalidateQueries({ queryKey: ["sku"] }),
    ])
  }

  async function toggleStatus(s: SpuResponse) {
    if (s.id == null) return
    const nextStatus = s.status === 1 ? 0 : 1
    setTogglingId(s.id)
    try {
      await updateSpuStatus(s.id, nextStatus)
      toast.success(`SPU ${s.spuCode} 已${nextStatus === 1 ? "启用" : "停用"}`)
      await queryClient.invalidateQueries({ queryKey: ["spu"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setTogglingId(null)
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="SPU"
        actions={
          <PermissionGate permission="goods:spu:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              新建 SPU
            </Button>
          </PermissionGate>
        }
      />

      <B2Table<SpuResponse>
        columns={[
          {
            key: "spuCode",
            header: "SPU 编码",
            cell: (s) => <span className="font-mono text-xs">{s.spuCode}</span>,
          },
          {
            key: "name",
            header: "产品名称",
            cell: (s) => (
              <div className="flex items-center gap-2.5">
                <GoodsThumbnail images={s.images} alt={s.name} />
                <span className="font-medium">{s.name}</span>
              </div>
            ),
          },
          {
            key: "categoryName",
            header: "分类",
            cell: (s) => s.categoryName || s.categoryCode || "—",
          },
          {
            key: "brand",
            header: "品牌",
            cell: (s) => s.brand || "—",
          },
          {
            key: "resolvedAttributes",
            header: "已解析属性",
            cell: (s) =>
              s.resolvedAttributes.length === 0 ? (
                <span className="text-muted-foreground">—</span>
              ) : (
                <div className="flex flex-wrap gap-1">
                  {s.resolvedAttributes.map((a) => (
                    <span
                      key={a.code}
                      className="bg-muted/60 rounded-md border px-1.5 py-0.5 text-xs"
                    >
                      {a.name}
                      {a.required ? "*" : ""}
                    </span>
                  ))}
                </div>
              ),
          },
          {
            key: "status",
            header: "状态",
            cell: (s) => (
              <B2Badge status={s.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (s) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(s.updatedAt)}</span>
            ),
          },
          {
            key: "actions",
            header: "",
            className: "text-right w-32",
            cell: (s) => (
              <div className="flex justify-end gap-1">
                {s.id != null && (
                  <Button
                    variant="ghost"
                    size="sm"
                    className="h-7 rounded-md px-2 text-xs"
                    disabled={togglingId === s.id}
                    onClick={(e) => {
                      e.stopPropagation()
                      toggleStatus(s)
                    }}
                  >
                    {s.status === 1 ? "停用" : "启用"}
                  </Button>
                )}
                <Button
                  variant="ghost"
                  size="sm"
                  className="h-7 rounded-md px-2 text-xs"
                  onClick={(e) => {
                    e.stopPropagation()
                    setEditTarget(s)
                  }}
                >
                  编辑
                </Button>
              </div>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(s) => s.spuCode}
        onRowClick={(s) => navigate({ to: "/goods/spus/$code", params: { code: s.spuCode } })}
        emptyText="暂无 SPU"
      />

      {editTarget && (
        <SpuDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑 SPU · ${editTarget.spuCode}`}
          description="修改 SPU 基础信息及属性组/额外属性绑定（编码创建后不可变更）"
          categoryOptions={categoryOptions}
          attributeGroupOptions={attributeGroupOptions}
          attributeDefOptions={attributeDefOptions}
          defaultValues={editDefaults}
          lockCode
          onSubmit={handleUpdate}
          submitLabel="保存修改"
        />
      )}

      {createOpen && (
        <SpuDialog
          open
          onOpenChange={setCreateOpen}
          title="新建 SPU"
          categoryOptions={categoryOptions}
          attributeGroupOptions={attributeGroupOptions}
          attributeDefOptions={attributeDefOptions}
          onSubmit={handleCreate}
          submitLabel="创建"
        />
      )}
    </div>
  )
}
