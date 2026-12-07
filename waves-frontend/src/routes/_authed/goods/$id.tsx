import { Button } from "@/components/ui/button"
import {
  ActionButton,
  B2Badge,
  B2Breadcrumb,
  B2DetailHeader,
  B2DetailSkeleton,
  B2ErrorCard,
  InfoCard,
  SectionTitle,
} from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import { BindShopDialog, LinkSkuDialog } from "@/features/goods/goods-dialog"
import { ApiError } from "@/lib/api/client"
import { updateGoodsStatus } from "@/lib/api/goods"
import { useGoods } from "@/lib/queries/use-goods"
import {
  AttributeValueTypeLabels,
  SalesPlatformLabels,
  type SalesStatus,
  SalesStatusLabels,
} from "@/lib/schemas/common"
import type { AttributeTriple } from "@/lib/schemas/goods"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute } from "@tanstack/react-router"
import { useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/goods/$id")({
  component: GoodsDetailPage,
})

function GoodsDetailPage() {
  const { id } = Route.useParams()
  const { data, isLoading, error } = useGoods(id)
  const queryClient = useQueryClient()
  const [pending, setPending] = useState<string | null>(null)
  const [linkOpen, setLinkOpen] = useState(false)
  const [bindShopOpen, setBindShopOpen] = useState(false)

  async function runStatus(label: string, salesStatus: SalesStatus) {
    if (!data || data.id == null) return
    setPending(label)
    try {
      await updateGoodsStatus(data.id, salesStatus)
      toast.success(`已${label}`)
      await queryClient.invalidateQueries({ queryKey: ["goods"] })
    } catch (e) {
      toast.error(e instanceof ApiError || e instanceof Error ? e.message : String(e))
    } finally {
      setPending(null)
    }
  }

  if (isLoading) return <B2DetailSkeleton cards={8} />
  if (error || !data) {
    return <B2ErrorCard message={(error as Error | null)?.message} />
  }

  const canModify = data.id != null

  return (
    <div className="space-y-5">
      <B2Breadcrumb backTo="/goods" domainLabel="平台商品" code={data.platformSku} />

      <B2DetailHeader
        code={data.platformSku}
        badge={<B2Badge status={data.salesStatus} labels={SalesStatusLabels} />}
        subtitle={data.name}
        actions={
          canModify ? (
            <>
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setBindShopOpen(true)}
              >
                变更所属店铺
              </Button>
              <Button
                size="sm"
                variant="outline"
                className="rounded-lg"
                disabled={pending !== null}
                onClick={() => setLinkOpen(true)}
              >
                {data.relatedSkuCode ? "换绑 SKU" : "关联 SKU"}
              </Button>
              {data.salesStatus !== "ON_SALE" && (
                <ActionButton
                  label="上架"
                  pending={pending === "上架"}
                  disabled={pending !== null || !data.relatedSkuCode}
                  onClick={() => runStatus("上架", "ON_SALE")}
                />
              )}
              {data.salesStatus === "ON_SALE" && (
                <>
                  <ActionButton
                    label="暂停"
                    variant="outline"
                    pending={pending === "暂停"}
                    disabled={pending !== null}
                    onClick={() => runStatus("暂停", "SUSPENDED")}
                  />
                  <ActionButton
                    label="下架"
                    variant="outline"
                    pending={pending === "下架"}
                    disabled={pending !== null}
                    onClick={() => runStatus("下架", "OFF_SALE")}
                  />
                </>
              )}
              {data.salesStatus === "SUSPENDED" && (
                <ActionButton
                  label="下架"
                  variant="outline"
                  pending={pending === "下架"}
                  disabled={pending !== null}
                  onClick={() => runStatus("下架", "OFF_SALE")}
                />
              )}
            </>
          ) : undefined
        }
      />

      {!data.relatedSkuCode && (
        <div className="rounded-lg border border-amber-200 bg-amber-50 px-4 py-2.5 text-xs text-amber-800">
          尚未关联内部产品 SKU，请先点击「关联 SKU」后再上架销售。
        </div>
      )}

      <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
        <InfoCard label="商品名称">{data.name}</InfoCard>
        <InfoCard label="所属店铺">
          <span className="font-mono">{data.shopCode}</span>
        </InfoCard>
        <InfoCard label="平台 SKU">{data.platformSku}</InfoCard>
        <InfoCard label="销售平台">
          {SalesPlatformLabels[data.salesPlatform] ?? data.salesPlatform}
        </InfoCard>
        <InfoCard label="销售 ID">{data.salesId}</InfoCard>
        <InfoCard label="销售状态">
          <B2Badge status={data.salesStatus} labels={SalesStatusLabels} />
        </InfoCard>
        <InfoCard label="关联 SKU">
          {data.relatedSkuCode ? (
            <div className="flex flex-wrap items-center gap-1.5">
              <DocRef type="sku" code={data.relatedSkuCode} />
              {data.relatedSkuName && (
                <span className="text-muted-foreground font-sans text-xs font-normal">
                  {data.relatedSkuName}
                </span>
              )}
            </div>
          ) : (
            "—"
          )}
        </InfoCard>
        <InfoCard label="创建时间">{formatDateTime(data.createdAt)}</InfoCard>
        <InfoCard label="更新时间">{formatDateTime(data.updatedAt)}</InfoCard>
      </div>

      <SectionTitle note={`${data.productAttributes.length} 项`}>商品属性</SectionTitle>
      <AttributeCardsGrid items={data.productAttributes} emptyText="暂无商品属性" />

      <SectionTitle note={`${data.platformAttributes.length} 项`}>平台属性</SectionTitle>
      <AttributeCardsGrid items={data.platformAttributes} emptyText="暂无平台属性" />

      {data.id != null && (
        <>
          <LinkSkuDialog
            open={linkOpen}
            onOpenChange={setLinkOpen}
            goodsId={data.id}
            platformSku={data.platformSku}
            currentSkuCode={data.relatedSkuCode}
          />
          <BindShopDialog
            open={bindShopOpen}
            onOpenChange={setBindShopOpen}
            goodsId={data.id}
            platformSku={data.platformSku}
            salesPlatform={data.salesPlatform}
            currentShopCode={data.shopCode}
          />
        </>
      )}
    </div>
  )
}

function AttributeCardsGrid({
  items,
  emptyText,
}: {
  items: AttributeTriple[]
  emptyText: string
}) {
  if (items.length === 0) {
    return (
      <div className="text-muted-foreground rounded-xl border px-4 py-6 text-center text-sm">
        {emptyText}
      </div>
    )
  }

  return (
    <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 md:grid-cols-4">
      {items.map((a) => (
        <div key={a.code} className="rounded-lg border px-4 py-3">
          <div className="flex items-center justify-between gap-2">
            <span className="text-muted-foreground text-xs font-medium">{a.name}</span>
            <B2Badge status={a.valueType} labels={AttributeValueTypeLabels} />
          </div>
          <div className="mt-1 font-mono text-sm font-medium">
            {a.value || "—"}
            {a.value && a.unit ? ` ${a.unit}` : ""}
          </div>
          <div className="text-muted-foreground mt-0.5 font-mono text-[11px]">{a.code}</div>
        </div>
      ))}
    </div>
  )
}
