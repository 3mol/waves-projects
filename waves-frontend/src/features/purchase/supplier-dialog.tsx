import { Field } from "@/components/form/field"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Label } from "@/components/ui/label"
import { ApiError } from "@/lib/api/client"
import { createSupplier, updateSupplierByCode } from "@/lib/api/purchase"
import type { SupplierResponse } from "@/lib/schemas/purchase"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function SupplierDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: SupplierResponse | null
}) {
  const isEdit = initial !== null
  const queryClient = useQueryClient()

  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [contactName, setContactName] = useState("")
  const [contactPhone, setContactPhone] = useState("")
  const [address, setAddress] = useState("")
  const [shopUrl, setShopUrl] = useState("")
  const [status, setStatus] = useState(1)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
      setContactName(initial.contactName)
      setContactPhone(initial.contactPhone)
      setAddress(initial.address)
      setShopUrl(initial.shopUrl)
      setStatus(initial.status)
    } else {
      setCode("")
      setName("")
      setContactName("")
      setContactPhone("")
      setAddress("")
      setShopUrl("")
      setStatus(1)
    }
  }, [open, initial])

  const valid = (isEdit || code.trim() !== "") && name.trim() !== ""

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateSupplierByCode(initial.code, {
          name: name.trim(),
          contactName: contactName.trim(),
          contactPhone: contactPhone.trim(),
          address: address.trim(),
          shopUrl: shopUrl.trim(),
          status,
        })
        toast.success(`供应商 ${initial.code} 已更新`)
      } else {
        await createSupplier({
          code: code.trim(),
          name: name.trim(),
          contactName: contactName.trim(),
          contactPhone: contactPhone.trim(),
          address: address.trim(),
          shopUrl: shopUrl.trim(),
        })
        toast.success(`供应商 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["supplier"] }),
        queryClient.invalidateQueries({ queryKey: ["purchase-analysis"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>{isEdit ? `编辑供应商 · ${initial?.code}` : "新建供应商"}</DialogTitle>
          <DialogDescription>
            {isEdit
              ? "修改供应商联系信息或启停状态（编码创建后不可变更）"
              : "登记上游供货商档案用于采购与对账结算"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="supplier-code"
              label="供应商编码"
              required
              disabled={isEdit}
              value={code}
              onChange={setCode}
              placeholder="SUP-SZ-01"
            />
            <Field
              id="supplier-name"
              label="供应商名称"
              required
              value={name}
              onChange={setName}
              placeholder="深圳市xx贸易有限公司"
            />
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <Field
              id="supplier-contact"
              label="联系人"
              value={contactName}
              onChange={setContactName}
              placeholder="张先生"
            />
            <Field
              id="supplier-phone"
              label="联系电话"
              value={contactPhone}
              onChange={setContactPhone}
              placeholder="13800138000"
            />
          </div>

          <Field
            id="supplier-address"
            label="联系地址"
            value={address}
            onChange={setAddress}
            placeholder="广东省深圳市..."
          />

          <Field
            id="supplier-shop-url"
            label="店铺链接（如 1688 旺铺）"
            value={shopUrl}
            onChange={setShopUrl}
            placeholder="https://m.1688.com/winport/..."
          />

          {isEdit && (
            <div className="space-y-1.5">
              <Label htmlFor="supplier-status">启停状态</Label>
              <select
                id="supplier-status"
                value={status}
                onChange={(e) => setStatus(Number(e.target.value))}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                <option value={1}>启用</option>
                <option value={0}>停用</option>
              </select>
            </div>
          )}

          {error && <p className="text-destructive text-sm">{error}</p>}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建供应商"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
