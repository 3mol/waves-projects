import { B2Badge, B2PageHeader, type B2Pagination, B2Table } from "@/features/common/b2"
import { DocRef, resolveSourceDocType } from "@/features/common/doc-ref"
import { useInventoryTransactionList } from "@/lib/queries/use-inventory"
import { InventoryQtyTypeLabels, InventoryTxTypeLabels } from "@/lib/schemas/common"
import type { InventoryTransaction } from "@/lib/schemas/inventory"
import { formatDateTime } from "@/lib/utils"
import { createFileRoute } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed/inventory/transactions/")({
  component: InventoryTransactionListPage,
})

function InventoryTransactionListPage() {
  const { content, total, pagination, isLoading, error } = useInventoryTransactionList()

  const b2Pagination: B2Pagination | undefined = pagination
    ? {
        page: pagination.page,
        size: pagination.size,
        total,
        onPageChange: pagination.onPageChange,
        onSizeChange: pagination.onSizeChange,
      }
    : undefined

  return (
    <div className="space-y-5">
      <B2PageHeader title="库存日志" />

      <B2Table<InventoryTransaction>
        columns={[
          {
            key: "createdAt",
            header: "时间",
            cell: (tx) => (
              <span className="whitespace-nowrap text-xs">{formatDateTime(tx.createdAt)}</span>
            ),
          },
          {
            key: "warehouseCode",
            header: "仓库",
            cell: (tx) => <span className="font-mono text-xs">{tx.warehouseCode}</span>,
          },
          {
            key: "skuCode",
            header: "SKU",
            cell: (tx) => <DocRef type="sku" code={tx.skuCode} />,
          },
          {
            key: "txType",
            header: "变动类型",
            cell: (tx) => <B2Badge status={tx.txType} labels={InventoryTxTypeLabels} />,
          },
          {
            key: "qtyType",
            header: "数量桶",
            cell: (tx) => InventoryQtyTypeLabels[tx.qtyType] ?? tx.qtyType,
          },
          {
            key: "quantity",
            header: "变动量",
            className: "text-right",
            cell: (tx) => {
              const delta = tx.balanceAfter - tx.balanceBefore
              const tone =
                delta > 0 ? "text-emerald-600" : delta < 0 ? "text-red-600" : "text-foreground"
              const sign = delta > 0 ? "+" : ""
              return (
                <span className={`font-mono font-medium ${tone}`}>
                  {sign}
                  {delta}
                </span>
              )
            },
          },
          {
            key: "balanceBefore",
            header: "变动前",
            className: "text-right",
            cell: (tx) => <span className="font-mono">{tx.balanceBefore}</span>,
          },
          {
            key: "balanceAfter",
            header: "变动后",
            className: "text-right",
            cell: (tx) => <span className="font-mono">{tx.balanceAfter}</span>,
          },
          {
            key: "referenceType",
            header: "来源类型",
            cell: (tx) => <span className="text-xs">{tx.referenceType || "—"}</span>,
          },
          {
            key: "referenceCode",
            header: "来源单号",
            cell: (tx) => (
              <DocRef
                type={resolveSourceDocType(tx.referenceType, tx.referenceCode)}
                code={tx.referenceCode}
              />
            ),
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={b2Pagination}
        rowKey={(tx) => String(tx.id ?? `${tx.createdAt}:${tx.skuCode}:${tx.referenceCode}`)}
        emptyText="暂无库存流水"
      />
    </div>
  )
}
