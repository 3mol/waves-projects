import { B2ErrorCard, B2Table, FilterChips, KpiCard } from "@/features/common/b2"
import { DocRef } from "@/features/common/doc-ref"
import {
  usePurchaseAnalysisBySku,
  usePurchaseAnalysisBySupplier,
  usePurchaseAnalysisSummary,
} from "@/lib/queries/use-purchase"
import type { SkuPurchaseAnalysis, SupplierPurchaseAnalysis } from "@/lib/schemas/purchase"
import { formatMoney } from "@/lib/utils"
import { useState } from "react"

export function PurchaseAnalysisPanel() {
  const [dimension, setDimension] = useState(0)
  const summary = usePurchaseAnalysisSummary(true)
  const bySupplier = usePurchaseAnalysisBySupplier(dimension === 0)
  const bySku = usePurchaseAnalysisBySku(dimension === 1)

  return (
    <div className="space-y-5">
      {summary.error ? (
        <B2ErrorCard message={(summary.error as Error).message} />
      ) : (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          <div className="rounded-xl border bg-card px-4 pt-3 pb-2.5">
            <div className="text-muted-foreground flex items-center gap-1.5 text-[11.5px] font-semibold">
              <span className="text-[15px] leading-none">💰</span>
              累计采购总额
            </div>
            <div className="mt-0.5 font-mono text-2xl font-medium tracking-tight text-b2-accent">
              {summary.isLoading ? "–" : formatMoney(summary.data?.totalAmount ?? 0)}
            </div>
          </div>
          <KpiCard
            emoji="📦"
            label="采购单总数"
            value={summary.data?.totalPurchaseOrderCount ?? 0}
            loading={summary.isLoading}
          />
          <KpiCard
            emoji="🤝"
            label="活跃供应商数"
            value={summary.data?.activeSupplierCount ?? 0}
            tone="text-emerald-600"
            loading={summary.isLoading}
          />
        </div>
      )}

      <FilterChips
        items={["按供应商分析", "按 SKU 分析"]}
        active={dimension}
        onChange={setDimension}
      />

      {dimension === 0 ? (
        <B2Table<SupplierPurchaseAnalysis>
          columns={[
            {
              key: "supplierCode",
              header: "供应商编码",
              cell: (r) => <span className="font-mono text-xs">{r.supplierCode}</span>,
            },
            {
              key: "supplierName",
              header: "供应商名称",
              cell: (r) => <span className="font-medium">{r.supplierName || "—"}</span>,
            },
            {
              key: "purchaseOrderCount",
              header: "采购单数",
              className: "text-right",
              cell: (r) => <span className="font-mono">{r.purchaseOrderCount}</span>,
            },
            {
              key: "totalQuantity",
              header: "采购总量",
              className: "text-right",
              cell: (r) => <span className="font-mono">{r.totalQuantity}</span>,
            },
            {
              key: "totalAmount",
              header: "采购总额",
              className: "text-right",
              cell: (r) => <span className="font-mono">{formatMoney(r.totalAmount)}</span>,
            },
          ]}
          data={bySupplier.data ?? []}
          loading={bySupplier.isLoading}
          error={bySupplier.error as Error | null}
          rowKey={(r) => r.supplierCode}
          emptyText="暂无供应商采购数据"
        />
      ) : (
        <B2Table<SkuPurchaseAnalysis>
          columns={[
            {
              key: "skuCode",
              header: "SKU",
              cell: (r) => <DocRef type="sku" code={r.skuCode} />,
            },
            {
              key: "purchaseQuantity",
              header: "采购总量",
              className: "text-right",
              cell: (r) => <span className="font-mono">{r.purchaseQuantity}</span>,
            },
            {
              key: "avgUnitPrice",
              header: "平均采购单价",
              className: "text-right",
              cell: (r) => <span className="font-mono">{formatMoney(r.avgUnitPrice)}</span>,
            },
            {
              key: "totalAmount",
              header: "采购总额",
              className: "text-right",
              cell: (r) => <span className="font-mono">{formatMoney(r.totalAmount)}</span>,
            },
          ]}
          data={bySku.data ?? []}
          loading={bySku.isLoading}
          error={bySku.error as Error | null}
          rowKey={(r) => r.skuCode}
          emptyText="暂无 SKU 采购数据"
        />
      )}
    </div>
  )
}
