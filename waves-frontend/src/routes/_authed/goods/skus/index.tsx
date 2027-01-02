import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import { B2Badge, B2PageHeader, B2Table, auditTimeColumn } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { BundleSkuDialog } from "@/features/goods/bundle-sku-dialog"
import { GoodsThumbnail } from "@/features/goods/goods-image-gallery"
import { SkuDialog } from "@/features/goods/sku-dialog"
import { SkuPriceDialog } from "@/features/goods/sku-price-dialog"
import { ExportDialog } from "@/features/tasks/export-dialog"
import { ImportDialog } from "@/features/tasks/import-dialog"
import { createSingleSku, updateSkuByCode } from "@/lib/api/goods"
import { useSkuList, useSpuOptions } from "@/lib/queries/use-goods"
import { SkuTypeLabels } from "@/lib/schemas/common"
import type { SkuResponse } from "@/lib/schemas/goods"
import { formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { DownloadIcon, UploadIcon } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/skus/")({
  component: SkuListPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function SkuListPage() {
  const { content, pagination, isLoading, error } = useSkuList()
  const { data: spus } = useSpuOptions()
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [editTarget, setEditTarget] = useState<SkuResponse | null>(null)
  const [priceTarget, setPriceTarget] = useState<SkuResponse | null>(null)
  const [createSingleOpen, setCreateSingleOpen] = useState(false)
  const [createBundleOpen, setCreateBundleOpen] = useState(false)
  const [importOpen, setImportOpen] = useState(false)
  const [exportOpen, setExportOpen] = useState(false)

  const spuOptions = useMemo(
    () => (spus ?? []).map((s) => ({ value: s.spuCode, label: s.name })),
    [spus],
  )

  const editDefaults = useMemo(
    () =>
      editTarget
        ? {
            skuCode: editTarget.skuCode,
            name: editTarget.name,
            price: String(editTarget.price),
            attributes: editTarget.attributes.map((a) => ({ code: a.code, value: a.value })),
            images: editTarget.images,
          }
        : undefined,
    [editTarget],
  )

  async function handleCreateSingle(v: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
    images: string
  }) {
    await createSingleSku(v)
    toast.success("SKU 已创建")
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  async function handleUpdateSingle(v: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
    images: string
  }) {
    if (!editTarget) return
    await updateSkuByCode(editTarget.skuCode, {
      name: v.name,
      price: v.price,
      attributes: v.attributes,
      images: v.images,
    })
    toast.success(`SKU ${editTarget.skuCode} 已更新`)
    setEditTarget(null)
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="SKU"
        actions={
          <>
            <PermissionGate permission={["task:import:create", "goods:sku:write"]} mode="all">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setImportOpen(true)}
              >
                <UploadIcon className="size-4" /> 导入
              </Button>
            </PermissionGate>
            <PermissionGate permission={["task:export:create", "goods:sku:read"]} mode="all">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setExportOpen(true)}
              >
                <DownloadIcon className="size-4" /> 导出
              </Button>
            </PermissionGate>
            <PermissionGate permission="goods:sku:write">
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setCreateBundleOpen(true)}
              >
                新建组合 SKU
              </Button>
              <Button size="sm" className="rounded-lg" onClick={() => setCreateSingleOpen(true)}>
                新建单品 SKU
              </Button>
            </PermissionGate>
          </>
        }
      />

      <B2Table<SkuResponse>
        columns={[
          {
            key: "skuCode",
            header: "SKU 编码",
            cell: (s) => <span className="font-mono text-xs">{s.skuCode}</span>,
          },
          {
            key: "spuCode",
            header: "所属 SPU",
            cell: (s) => <DocRef type="spu" code={s.spuCode} />,
          },
          {
            key: "name",
            header: "名称",
            cell: (s) => (
              <div className="flex items-center gap-2.5">
                <GoodsThumbnail images={s.images} alt={s.name} />
                <span className="font-medium">{s.name}</span>
              </div>
            ),
          },
          {
            key: "type",
            header: "类型",
            cell: (s) => <B2Badge status={s.type} labels={SkuTypeLabels} />,
          },
          {
            key: "price",
            header: "价格",
            className: "text-right",
            cell: (s) => <span className="font-mono">{formatMoney(s.price)}</span>,
          },
          {
            key: "attributes",
            header: "变体属性 / 组件",
            cell: (s) => {
              if (s.type === "BUNDLE") {
                const comps = s.components ?? []
                if (comps.length === 0) return <span className="text-muted-foreground">—</span>
                return (
                  <div className="flex flex-wrap gap-1">
                    {comps.map((c) => (
                      <span
                        key={c.componentSkuCode}
                        className="bg-muted/60 rounded-md border px-1.5 py-0.5 font-mono text-xs"
                      >
                        {c.componentSkuCode} × {c.quantity}
                      </span>
                    ))}
                  </div>
                )
              }
              if (s.attributes.length === 0) return <span className="text-muted-foreground">—</span>
              return (
                <div className="flex flex-wrap gap-1">
                  {s.attributes.map((a) => (
                    <span
                      key={a.code}
                      className="bg-muted/60 rounded-md border px-1.5 py-0.5 text-xs"
                    >
                      {a.name}：{a.value || "—"}
                    </span>
                  ))}
                </div>
              )
            },
          },
          {
            key: "status",
            header: "状态",
            cell: (s) => (
              <B2Badge status={s.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
          auditTimeColumn<SkuResponse>(),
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
                    onClick={(e) => {
                      e.stopPropagation()
                      setPriceTarget(s)
                    }}
                  >
                    调价
                  </Button>
                )}
                {s.type === "SINGLE" && (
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
                )}
              </div>
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(s) => s.skuCode}
        onRowClick={(s) => navigate({ to: "/goods/skus/$code", params: { code: s.skuCode } })}
        emptyText="暂无 SKU"
      />

      {editTarget && (
        <SkuDialog
          open
          onOpenChange={(o) => !o && setEditTarget(null)}
          title={`编辑 SKU · ${editTarget.skuCode}`}
          description="修改 SKU 名称、价格与变体属性"
          spuOptions={spuOptions}
          defaultSpuCode={editTarget.spuCode}
          lockSpu
          lockCode
          defaultValues={editDefaults}
          onSubmit={handleUpdateSingle}
          submitLabel="保存修改"
        />
      )}

      {createSingleOpen && (
        <SkuDialog
          open
          onOpenChange={setCreateSingleOpen}
          title="新建单品 SKU"
          spuOptions={spuOptions}
          onSubmit={handleCreateSingle}
          submitLabel="创建"
        />
      )}

      <BundleSkuDialog
        open={createBundleOpen}
        onOpenChange={setCreateBundleOpen}
        spuOptions={spuOptions}
      />

      <SkuPriceDialog
        open={priceTarget !== null}
        onOpenChange={(o) => !o && setPriceTarget(null)}
        sku={
          priceTarget && priceTarget.id != null
            ? {
                id: priceTarget.id,
                skuCode: priceTarget.skuCode,
                name: priceTarget.name,
                price: priceTarget.price,
              }
            : null
        }
      />

      {importOpen && (
        <ImportDialog open onOpenChange={setImportOpen} defaultType="importer.goods.sku" />
      )}
      {exportOpen && (
        <ExportDialog open onOpenChange={setExportOpen} defaultType="importer.goods.sku" />
      )}
    </div>
  )
}
