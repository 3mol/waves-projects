import { Button } from "@/components/ui/button"
import {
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
import { GoodsImageGallery } from "@/features/goods/goods-image-gallery"
import { SkuDialog } from "@/features/goods/sku-dialog"
import { SkuPriceDialog } from "@/features/goods/sku-price-dialog"
import { updateSkuByCode } from "@/lib/api/goods"
import { useGoodsBySku, useSku, useSpu, useSpuOptions } from "@/lib/queries/use-goods"
import { splitImageUrlList } from "@/lib/schemas/asset"
import {
  AttributeValueTypeLabels,
  SalesPlatformLabels,
  SalesStatusLabels,
  SkuTypeLabels,
} from "@/lib/schemas/common"
import type { AttributeTriple, BundleComponentResponse, GoodsResponse } from "@/lib/schemas/goods"
import { formatDateTime, formatMoney } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, createFileRoute, useNavigate } from "@tanstack/react-router"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/skus/$code")({
  component: SkuDetailPage,
})

const STATUS_LABELS: Record<string, string> = {
  ENABLED: "启用",
  DISABLED: "停用",
}

function SkuDetailPage() {
  const { code } = Route.useParams()
  const { data: sku, isLoading, error } = useSku(code)
  const { data: spu } = useSpu(sku?.spuCode)
  const { data: relatedGoods, isLoading: goodsLoading, error: goodsError } = useGoodsBySku(code)
  const { data: allSpus } = useSpuOptions()
  const queryClient = useQueryClient()
  const navigate = useNavigate()

  const [editOpen, setEditOpen] = useState(false)
  const [priceOpen, setPriceOpen] = useState(false)

  const spuOptions = useMemo(
    () => (allSpus ?? []).map((s) => ({ value: s.spuCode, label: s.name })),
    [allSpus],
  )

  const editDefaults = useMemo(
    () =>
      sku
        ? {
            skuCode: sku.skuCode,
            name: sku.name,
            price: String(sku.price),
            attributes: sku.attributes.map((a) => ({ code: a.code, value: a.value })),
            images: sku.images,
          }
        : undefined,
    [sku],
  )

  async function handleUpdate(v: {
    spuCode: string
    skuCode: string
    name: string
    price: number
    attributes: { code: string; value: string }[]
    images: string
  }) {
    if (!sku) return
    await updateSkuByCode(sku.skuCode, {
      name: v.name,
      price: v.price,
      attributes: v.attributes,
      images: v.images,
    })
    toast.success("SKU 已更新")
    await queryClient.invalidateQueries({ queryKey: ["sku"] })
  }

  if (isLoading) return <B2DetailSkeleton cards={5} />
  if (error || !sku) {
    return <B2ErrorCard message={(error as Error | null)?.message} />
  }

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/goods/skus" domainLabel="SKU" code={sku.skuCode} />

      <B2DetailHeader
        code={sku.skuCode}
        badge={<B2Badge status={sku.type} labels={SkuTypeLabels} />}
        subtitle={sku.name}
        actions={
          <>
            {sku.id != null && (
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setPriceOpen(true)}
              >
                调价
              </Button>
            )}
            {sku.type === "SINGLE" && (
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                onClick={() => setEditOpen(true)}
              >
                编辑
              </Button>
            )}
          </>
        }
      />

      <div className="grid grid-cols-2 gap-3 md:grid-cols-5">
        <InfoCard label="SKU 名称">{sku.name}</InfoCard>
        <InfoCard label="所属 SPU">
          <div className="flex flex-wrap items-center gap-1.5">
            <DocRef type="spu" code={sku.spuCode} />
            {spu?.name && (
              <span className="text-muted-foreground font-sans text-xs font-normal">
                {spu.name}
              </span>
            )}
          </div>
        </InfoCard>
        <InfoCard label="类型">
          <B2Badge status={sku.type} labels={SkuTypeLabels} />
        </InfoCard>
        <InfoCard label="价格">{formatMoney(sku.price)}</InfoCard>
        <InfoCard label="状态">
          <B2Badge status={sku.status === 1 ? "ENABLED" : "DISABLED"} labels={STATUS_LABELS} />
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(sku.createdAt)}</InfoCard>
        <InfoCard label="修改时间">{formatDateTime(sku.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${splitImageUrlList(sku.images).length} 张`}>SKU 图片</SectionTitle>
      <GoodsImageGallery images={sku.images} />

      {(sku.type === "SINGLE" || sku.attributes.length > 0) && (
        <>
          <SectionTitle note={`${sku.attributes.length} 项`}>变体属性</SectionTitle>
          <B2Table<AttributeTriple>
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
                key: "value",
                header: "属性值",
                cell: (a) => (
                  <span className="font-mono">
                    {a.value || "—"}
                    {a.value && a.unit ? ` ${a.unit}` : ""}
                  </span>
                ),
              },
              {
                key: "valueType",
                header: "值类型",
                cell: (a) => <B2Badge status={a.valueType} labels={AttributeValueTypeLabels} />,
              },
            ]}
            data={sku.attributes}
            rowKey={(a) => a.code}
            emptyText="无变体属性，请先在所属 SPU 上绑定属性组或额外属性"
          />
        </>
      )}

      {sku.type === "BUNDLE" && (
        <>
          <SectionTitle note={`${sku.components?.length ?? 0} 个单品`}>组合品组件</SectionTitle>
          <B2Table<BundleComponentResponse>
            columns={[
              {
                key: "componentSkuCode",
                header: "组件 SKU",
                cell: (c) => <DocRef type="sku" code={c.componentSkuCode} />,
              },
              {
                key: "componentSkuName",
                header: "组件名称",
                cell: (c) => c.componentSkuName || "—",
              },
              {
                key: "quantity",
                header: "组成数量",
                className: "text-right",
                cell: (c) => <span className="font-mono">{c.quantity}</span>,
              },
            ]}
            data={sku.components ?? []}
            rowKey={(c) => c.componentSkuCode}
            emptyText="暂无组件"
          />
        </>
      )}

      <SectionTitle note={`${relatedGoods?.length ?? 0} 个`}>关联平台商品</SectionTitle>
      <B2Table<GoodsResponse>
        columns={[
          {
            key: "shopCode",
            header: "所属店铺",
            cell: (g) => <span className="font-mono text-xs">{g.shopCode}</span>,
          },
          {
            key: "platformSku",
            header: "平台 SKU",
            cell: (g) =>
              g.id != null ? (
                <Link
                  to="/goods/$id"
                  params={{ id: String(g.id) }}
                  onClick={(e) => e.stopPropagation()}
                  className="text-primary font-mono text-xs underline-offset-2 hover:underline"
                >
                  {g.platformSku}
                </Link>
              ) : (
                <span className="font-mono text-xs">{g.platformSku}</span>
              ),
          },
          {
            key: "name",
            header: "商品名称",
            cell: (g) => g.name,
          },
          {
            key: "salesPlatform",
            header: "销售平台",
            cell: (g) => SalesPlatformLabels[g.salesPlatform] ?? g.salesPlatform,
          },
          {
            key: "salesStatus",
            header: "销售状态",
            cell: (g) => <B2Badge status={g.salesStatus} labels={SalesStatusLabels} />,
          },
          {
            key: "createdAt",
            header: "创建时间",
            cell: (g) => (
              <span className="text-muted-foreground text-xs">{formatDateTime(g.createdAt)}</span>
            ),
          },
        ]}
        data={relatedGoods ?? []}
        loading={goodsLoading}
        error={goodsError as Error | null}
        rowKey={(g) => String(g.id ?? `${g.shopCode}:${g.platformSku}`)}
        onRowClick={(g) => {
          if (g.id != null) {
            navigate({ to: "/goods/$id", params: { id: String(g.id) } })
          }
        }}
        emptyText="暂未关联任何平台商品"
      />

      {editOpen && (
        <SkuDialog
          open
          onOpenChange={setEditOpen}
          title={`编辑 SKU · ${sku.skuCode}`}
          description="修改 SKU 名称、价格与变体属性"
          spuOptions={spuOptions}
          defaultSpuCode={sku.spuCode}
          lockSpu
          lockCode
          defaultValues={editDefaults}
          onSubmit={handleUpdate}
          submitLabel="保存修改"
        />
      )}

      <SkuPriceDialog
        open={priceOpen}
        onOpenChange={setPriceOpen}
        sku={
          sku.id != null
            ? { id: sku.id, skuCode: sku.skuCode, name: sku.name, price: sku.price }
            : null
        }
      />
    </div>
  )
}
