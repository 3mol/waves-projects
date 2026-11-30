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
import { createWarehouse, updateWarehouseByCode } from "@/lib/api/inventory"
import { useDictOptions } from "@/lib/queries/use-base"
import { WarehouseTypeLabels, WarehouseTypeSchema } from "@/lib/schemas/common"
import type { WarehouseResponse } from "@/lib/schemas/inventory"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"
import type { z } from "zod"

type WarehouseType = z.infer<typeof WarehouseTypeSchema>

export function WarehouseDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: WarehouseResponse | null
}) {
  const isEdit = initial !== null
  const queryClient = useQueryClient()
  const countryOptions = useDictOptions("COUNTRY_CODE", open)
  const regionOptions = useDictOptions("WAREHOUSE_REGION", open)

  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [address, setAddress] = useState("")
  const [type, setType] = useState<WarehouseType>("SELF_OWNED")
  const [countryCode, setCountryCode] = useState("")
  const [regionCode, setRegionCode] = useState("")
  const [status, setStatus] = useState(1)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
      setAddress(initial.address)
      setType(initial.type)
      setCountryCode(initial.countryCode ?? "")
      setRegionCode(initial.regionCode ?? "")
      setStatus(initial.status)
    } else {
      setCode("")
      setName("")
      setAddress("")
      setType("SELF_OWNED")
      setCountryCode("")
      setRegionCode("")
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
        await updateWarehouseByCode(initial.code, {
          name: name.trim(),
          address: address.trim(),
          type,
          status,
          countryCode: countryCode || null,
          regionCode: regionCode || null,
        })
        toast.success(`仓库 ${initial.code} 已更新`)
      } else {
        await createWarehouse({
          code: code.trim(),
          name: name.trim(),
          address: address.trim(),
          type,
          countryCode: countryCode || null,
          regionCode: regionCode || null,
        })
        toast.success(`仓库 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await queryClient.invalidateQueries({ queryKey: ["warehouse"] })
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
          <DialogTitle>{isEdit ? `编辑仓库 · ${initial?.code}` : "新建仓库"}</DialogTitle>
          <DialogDescription>
            {isEdit
              ? "修改仓库基础信息、国家/区域或启停状态（编码创建后不可变更）"
              : "创建一个新的物理或海外仓库用于库存及单据核算"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <Field
            id="warehouse-code"
            label="仓库编码"
            required
            disabled={isEdit}
            value={code}
            onChange={setCode}
            placeholder="WH-SZ-01"
          />
          <Field
            id="warehouse-name"
            label="仓库名称"
            required
            value={name}
            onChange={setName}
            placeholder="深圳保税主仓"
          />
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="warehouse-type">仓库类型</Label>
              <select
                id="warehouse-type"
                value={type}
                onChange={(e) => setType(e.target.value as WarehouseType)}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                {WarehouseTypeSchema.options.map((t) => (
                  <option key={t} value={t}>
                    {WarehouseTypeLabels[t] ?? t}
                  </option>
                ))}
              </select>
            </div>
            {isEdit && (
              <div className="space-y-1.5">
                <Label htmlFor="warehouse-status">启停状态</Label>
                <select
                  id="warehouse-status"
                  value={status}
                  onChange={(e) => setStatus(Number(e.target.value))}
                  className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
                >
                  <option value={1}>启用</option>
                  <option value={0}>停用</option>
                </select>
              </div>
            )}
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="warehouse-country">国家（二字码）</Label>
              <select
                id="warehouse-country"
                value={countryCode}
                onChange={(e) => setCountryCode(e.target.value)}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                <option value="">不指定</option>
                {(countryOptions.data ?? []).map((opt) => (
                  <option key={opt.code} value={opt.code}>
                    {opt.code} - {opt.label}
                  </option>
                ))}
              </select>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="warehouse-region">仓库区域</Label>
              <select
                id="warehouse-region"
                value={regionCode}
                onChange={(e) => setRegionCode(e.target.value)}
                className="border-input bg-background h-9 w-full rounded-md border px-3 text-sm"
              >
                <option value="">不指定</option>
                {(regionOptions.data ?? []).map((opt) => (
                  <option key={opt.code} value={opt.code}>
                    {opt.code} - {opt.label}
                  </option>
                ))}
              </select>
            </div>
          </div>
          <Field
            id="warehouse-address"
            label="仓库地址"
            value={address}
            onChange={setAddress}
            placeholder="广东省深圳市宝安区..."
          />

          {error && <p className="text-destructive text-sm">{error}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => onOpenChange(false)}>
              取消
            </Button>
            <Button type="submit" disabled={!valid || submitting}>
              {submitting ? "提交中…" : isEdit ? "保存修改" : "创建仓库"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
