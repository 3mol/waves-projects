import type { ComboboxOption } from "@/components/form/combobox"
import { Field } from "@/components/form/field"
import { MultiCombobox } from "@/components/form/multi-combobox"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { ApiError } from "@/lib/api/client"
import { createTransferFulfillment } from "@/lib/api/transfer"
import { useTransferOrderList } from "@/lib/queries/use-transfer"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

/**
 * 新建调拨履约：多张「已确认且未加入履约」的同目的仓调拨单合并为一个履约单。
 * 同目的仓约束由后端 FULFILLMENT_MERGE_POLICY_VIOLATION 兜底，前端提示候选单的目的仓辅助选择。
 */
export function FulfillmentCreateDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const { content: orders } = useTransferOrderList()
  const queryClient = useQueryClient()
  const [code, setCode] = useState("")
  const [memberCodes, setMemberCodes] = useState<string[]>([])
  const [remark, setRemark] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setCode("")
      setMemberCodes([])
      setRemark("")
      setSubmitError(null)
    }
  }, [open])

  // 候选成员：已确认、未加入任何履约（fulfillmentCode 为空）
  const candidates = useMemo(
    () => (orders ?? []).filter((o) => o.status === "CONFIRMED" && !o.fulfillmentCode),
    [orders],
  )
  const options: ComboboxOption[] = candidates.map((o) => ({
    value: o.transferOrderCode,
    label: `${o.transferOrderCode}（${o.fromWarehouseCode} → ${o.toWarehouseCode}）`,
  }))

  // 辅助：已选成员若目的仓不一致，前端先行提示（后端仍有兜底）
  const selectedDestWarehouses = [
    ...new Set(
      memberCodes
        .map((c) => candidates.find((o) => o.transferOrderCode === c)?.toWarehouseCode)
        .filter(Boolean),
    ),
  ]
  const destMismatch = selectedDestWarehouses.length > 1

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setSubmitError(null)
    try {
      await createTransferFulfillment({
        fulfillmentCode: code.trim(),
        memberOrderCodes: memberCodes,
        remark: remark.trim() || undefined,
      })
      toast.success("履约单已创建（待下发仓库）")
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["transfer-fulfillment"] })
      // 成员调拨单的 fulfillmentCode 变了，调拨单列表也要刷新
      await queryClient.invalidateQueries({ queryKey: ["transfer-order"] })
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  const valid = code.trim() !== "" && memberCodes.length > 0 && !destMismatch

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>新建调拨履约</DialogTitle>
          <DialogDescription>合并多张同目的仓的已确认调拨单；交运前仍可追加成员</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <Field
            id="fulfillmentCode"
            label="履约单编码"
            required
            value={code}
            onChange={setCode}
            placeholder="TF-2026-001"
          />
          <div className="space-y-1.5">
            <span className="text-sm font-medium">成员调拨单 *</span>
            <MultiCombobox
              options={options}
              value={memberCodes}
              onChange={setMemberCodes}
              placeholder="选择已确认的调拨单"
              emptyText="无候选（调拨单须已确认且未加入履约）"
            />
            {selectedDestWarehouses.length === 1 && (
              <p className="text-muted-foreground text-xs">目的仓：{selectedDestWarehouses[0]}</p>
            )}
            {destMismatch && (
              <p className="text-destructive text-xs">
                已选调拨单目的仓不一致（{selectedDestWarehouses.join(" / ")}
                ），履约单只能合并同目的仓的单
              </p>
            )}
          </div>
          <Field id="fulfillmentRemark" label="备注" value={remark} onChange={setRemark} />
          {submitError && <p className="text-destructive text-sm">{submitError}</p>}
          <DialogFooter>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "创建中…" : "创建"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
