import { PermissionGate } from "@/components/auth/permission-gate"
import { Button } from "@/components/ui/button"
import {
  ActionButton,
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
  B2Table,
  InfoCard,
  SectionTitle,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { BundleSkuDialog } from "@/features/goods/bundle-sku-dialog"
import { GoodsImageGallery, GoodsThumbnail } from "@/features/goods/goods-image-gallery"
import { SkuDialog } from "@/features/goods/sku-dialog"
import { SpuDialog } from "@/features/goods/spu-dialog"
import { ApiError } from "@/lib/api/client"
import { createSingleSku, updateSpuByCode, updateSpuStatus } from "@/lib/api/goods"
import {
  useAttributeDefOptions,
  useAttributeGroupOptions,
  useCategoryOptions,
  useSkusBySpu,
  useSpu,
  useSpuOptions,
} from "@/lib/queries/use-goods"
import { useSpuListingsBySpu } from "@/lib/queries/use-spu-publish"
import { splitImageUrlList } from "@/lib/schemas/asset"
import { AttributeValueTypeLabels, SkuTypeLabels } from "@/lib/schemas/common"
import type { ResolvedAttributeResponse, SkuSummaryResponse } from "@/lib/schemas/goods"
import { type SpuChannelListingResponse, SpuPublishStatusLabels } from "@/lib/schemas/spu-publish"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/spus/$code")({
  component: SpuDetailPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function SpuDetailPage() {
  const { code } = Route.useParams()
  const { data: spu, isLoading, error } = useSpu(code)
  const { data: skus, isLoading: skusLoading, error: skusError } = useSkusBySpu(code)
  const { data: categories } = useCategoryOptions()
  const { data: attributeGroups } = useAttributeGroupOptions()
  const { data: attributeDefs } = useAttributeDefOptions()
  const { data: allSpus } = useSpuOptions()
  const { data: publishListings, isLoading: listingsLoading } = useSpuListingsBySpu(code)
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [editOpen, setEditOpen] = useState(false)
  const [singleSkuOpen, setSingleSkuOpen] = useState(false)
  const [bundleSkuOpen, setBundleSkuOpen] = useState(false)
  const [statusPending, setStatusPending] = useState(false)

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
  const spuOptions = useMemo(
    () => (allSpus ?? []).map((s) => ({ value: s.spuCode, label: s.name })),
    [allSpus],
  )

  const editDefaults = useMemo(
    () =>
      spu
        ? {
            spuCode: spu.spuCode,
            name: spu.name,
            description: spu.description,
            categoryCode: spu.categoryCode,
            brand: spu.brand,
            images: spu.images,
            attributeGroupCodes: spu.attributeGroupCodes,
            extraAttributeCodes: spu.extraAttributeCodes,
          }
        : undefined,
    [spu],
  )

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
    if (!spu) return
    await updateSpuByCode(spu.spuCode, {
      name: v.name,
      description: v.description,
      categoryCode: v.categoryCode,
      brand: v.brand,
      images: v.images,
      attributeGroupCodes: v.attributeGroupCodes,
      extraAttributeCodes: v.extraAttributeCodes,
    })
    toast.success("SPU 已更新")
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ["spu"] }),
      queryClient.invalidateQueries({ queryKey: ["sku"] }),
    ])
  }

  async function handleToggleStatus() {
    if (!spu || spu.id == null) return
    const nextStatus = spu.status === 1 ? 0 : 1
    setStatusPending(true)
    try {
      await updateSpuStatus(spu.id, nextStatus)
      toast.success(`SPU 已${nextStatus === 1 ? "启用" : "停用"}`)
      await queryClient.invalidateQueries({ queryKey: ["spu"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setStatusPending(false)
    }
  }

  async function handleCreateSingleSku(v: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
    images: string
  }) {
    await createSingleSku(v)
    toast.success("单品 SKU 已创建")
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  if (isLoading) return <B2DetailSkeleton cards={6} />
  if (error || !spu) {
    return <B2ErrorCard message={(error as Error | null)?.message} />
  }

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/goods/spus" domainLabel="SPU" code={spu.spuCode} />

      <B2DetailHeader
        code={spu.spuCode}
        badge={
          <B2Badge status={spu.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
        }
        subtitle={spu.name}
        actions={
          <>
            <PermissionGate permission="goods:item:write">
              <Button
                size="sm"
                className="rounded-lg"
                disabled={statusPending}
                onClick={() =>
                  navigate({
                    to: "/goods/spus/$code/publish",
                    params: { code: spu.spuCode },
                    search: { shopCode: "MEDUSA" },
                  })
                }
              >
                刊登
              </Button>
            </PermissionGate>
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              disabled={statusPending}
              onClick={() => setSingleSkuOpen(true)}
            >
              新建单品 SKU
            </Button>
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              disabled={statusPending}
              onClick={() => setBundleSkuOpen(true)}
            >
              新建组合 SKU
            </Button>
            {spu.id != null && (
              <ActionButton
                label={spu.status === 1 ? "停用" : "启用"}
                variant="outline"
                pending={statusPending}
                onClick={handleToggleStatus}
              />
            )}
            <Button
              size="sm"
              variant="outline"
              className="rounded-lg"
              disabled={statusPending}
              onClick={() => setEditOpen(true)}
            >
              编辑
            </Button>
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-3">
        <InfoCard label="产品名称">{spu.name}</InfoCard>
        <InfoCard label="分类">
          {spu.categoryName ? `${spu.categoryName} (${spu.categoryCode})` : spu.categoryCode}
        </InfoCard>
        <InfoCard label="品牌">{spu.brand || "—"}</InfoCard>
        <InfoCard label="状态">
          <B2Badge status={spu.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(spu.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(spu.updatedAt)}</InfoCard>
        {spu.description && <InfoCard label="描述">{spu.description}</InfoCard>}
      </div>

      <SectionTitle note={`${splitImageUrlList(spu.images).length} 张`}>商品图片</SectionTitle>
      <GoodsImageGallery images={spu.images} />

      <SectionTitle
        note={`属性组 ${spu.attributeGroupCodes.length} · 额外属性 ${spu.extraAttributeCodes.length}`}
      >
        属性绑定与解析
      </SectionTitle>
      <div className="grid gap-3 rounded-xl border p-4 sm:grid-cols-2">
        <div>
          <div className="text-muted-foreground mb-1.5 text-xs font-medium">属性组</div>
          {spu.attributeGroupCodes.length === 0 ? (
            <span className="text-muted-foreground text-sm">未绑定属性组</span>
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {spu.attributeGroupCodes.map((c) => {
                const g = attributeGroups?.find((it) => it.groupCode === c)
                return (
                  <span key={c} className="bg-muted/60 rounded-md border px-2 py-0.5 text-xs">
                    {g?.name ?? c}
                    <span className="text-muted-foreground ml-1 font-mono">{c}</span>
                  </span>
                )
              })}
            </div>
          )}
        </div>
        <div>
          <div className="text-muted-foreground mb-1.5 text-xs font-medium">额外属性</div>
          {spu.extraAttributeCodes.length === 0 ? (
            <span className="text-muted-foreground text-sm">未绑定额外属性</span>
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {spu.extraAttributeCodes.map((c) => {
                const d = attributeDefs?.find((it) => it.code === c)
                return (
                  <span key={c} className="bg-muted/60 rounded-md border px-2 py-0.5 text-xs">
                    {d?.name ?? c}
                    <span className="text-muted-foreground ml-1 font-mono">{c}</span>
                  </span>
                )
              })}
            </div>
          )}
        </div>
      </div>

      <B2Table<ResolvedAttributeResponse>
        columns={[
          {
            key: "code",
            header: "属性编码",
            cell: (a) => <span className="font-mono text-xs">{a.code}</span>,
          },
          {
            key: "name",
            header: "属性名称",
            cell: (a) => a.name,
          },
          {
            key: "valueType",
            header: "值类型",
            cell: (a) => <B2Badge status={a.valueType} labels={AttributeValueTypeLabels} />,
          },
          {
            key: "unit",
            header: "单位",
            cell: (a) => a.unit || "—",
          },
          {
            key: "options",
            header: "枚举选项",
            cell: (a) =>
              a.options.length > 0 ? (
                <div className="flex flex-wrap gap-1">
                  {a.options.map((opt) => (
                    <span key={opt} className="bg-muted/60 rounded border px-1.5 py-0.5 text-xs">
                      {opt}
                    </span>
                  ))}
                </div>
              ) : (
                "—"
              ),
          },
          {
            key: "required",
            header: "必填",
            cell: (a) => (a.required ? "必填" : "可选"),
          },
        ]}
        data={spu.resolvedAttributes}
        rowKey={(a) => a.code}
        emptyText="未绑定任何变体属性"
      />

      <SectionTitle note={`${skus?.length ?? 0} 个`}>关联 SKU</SectionTitle>
      <B2Table<SkuSummaryResponse>
        columns={[
          {
            key: "skuCode",
            header: "SKU 编码",
            cell: (s) => <DocRef type="sku" code={s.skuCode} />,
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
            key: "status",
            header: "状态",
            cell: (s) => (
              <B2Badge status={s.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
            ),
          },
        ]}
        data={skus ?? []}
        loading={skusLoading}
        error={skusError as Error | null}
        rowKey={(s) => s.skuCode}
        onRowClick={(s) => navigate({ to: "/goods/skus/$code", params: { code: s.skuCode } })}
        emptyText="该 SPU 暂未创建 SKU"
      />

      <SectionTitle note={`${publishListings?.length ?? 0} 个店铺`}>渠道刊登状态</SectionTitle>
      <B2Table<SpuChannelListingResponse>
        columns={[
          {
            key: "shopCode",
            header: "店铺",
            cell: (row) => <span className="font-mono text-xs">{row.shopCode}</span>,
          },
          {
            key: "publishStatus",
            header: "刊登状态",
            cell: (row) => <B2Badge status={row.publishStatus} labels={SpuPublishStatusLabels} />,
          },
          {
            key: "externalProductId",
            header: "外部商品 ID",
            cell: (row) =>
              row.externalProductId ? (
                <span className="font-mono text-xs">{row.externalProductId}</span>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            key: "lastErrorMessage",
            header: "失败摘要",
            cell: (row) =>
              row.lastErrorMessage ? (
                <span className="block max-w-72 truncate text-xs text-red-700">
                  {row.lastErrorMessage}
                </span>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            key: "updatedAt",
            header: "更新时间",
            cell: (row) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(row.updatedAt)}</span>
            ),
          },
          {
            key: "action",
            header: "",
            className: "text-right",
            cell: (row) => (
              <Button
                type="button"
                size="sm"
                variant="outline"
                className="h-7 rounded-md text-xs"
                onClick={(e) => {
                  e.stopPropagation()
                  navigate({
                    to: "/goods/spus/$code/publish",
                    params: { code: spu.spuCode },
                    search: { shopCode: row.shopCode },
                  })
                }}
              >
                进入工作台
              </Button>
            ),
          },
        ]}
        data={publishListings ?? []}
        loading={listingsLoading}
        rowKey={(row) => String(row.id ?? `${row.spuCode}:${row.shopCode}`)}
        onRowClick={(row) =>
          navigate({
            to: "/goods/spus/$code/publish",
            params: { code: spu.spuCode },
            search: { shopCode: row.shopCode },
          })
        }
        emptyText="暂未向任何渠道刊登"
      />

      {editOpen && (
        <SpuDialog
          open
          onOpenChange={setEditOpen}
          title={`编辑 SPU · ${spu.spuCode}`}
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

      {singleSkuOpen && (
        <SkuDialog
          open
          onOpenChange={setSingleSkuOpen}
          title={`新建单品 SKU · ${spu.spuCode}`}
          spuOptions={spuOptions}
          defaultSpuCode={spu.spuCode}
          lockSpu
          onSubmit={handleCreateSingleSku}
          submitLabel="创建"
        />
      )}

      {bundleSkuOpen && (
        <BundleSkuDialog
          open
          onOpenChange={setBundleSkuOpen}
          spuOptions={spuOptions}
          defaultSpuCode={spu.spuCode}
          lockSpu
        />
      )}
    </div>
  )
}
