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
import { ApiError } from "@/lib/api/client"
import { createCategory, updateCategoryByCode } from "@/lib/api/goods"
import type { CategoryResponse } from "@/lib/schemas/goods"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function CategoryDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: CategoryResponse | null
}) {
  const isEdit = initial !== null
  const queryClient = useQueryClient()

  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
    } else {
      setCode("")
      setName("")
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
        await updateCategoryByCode(initial.code, { name: name.trim() })
        toast.success(`分类 ${initial.code} 已更新`)
      } else {
        await createCategory({ code: code.trim(), name: name.trim() })
        toast.success(`分类 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["category"] }),
        queryClient.invalidateQueries({ queryKey: ["spu"] }),
      ])
    } catch (err) {
      setError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>{isEdit ? `编辑分类 · ${initial?.code}` : "新建分类"}</DialogTitle>
          <DialogDescription>
            {isEdit ? "修改分类名称（分类编码创建后不可变更）" : "创建 SPU 归属的商品分类"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <Field
            id="category-code"
            label="分类编码"
            required
            disabled={isEdit}
            value={code}
            onChange={setCode}
            placeholder="CAT-APPAREL"
          />
          <Field
            id="category-name"
            label="分类名称"
            required
            value={name}
            onChange={setName}
            placeholder="服饰鞋帽"
          />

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
            <Button type="submit" disabled={submitting || !valid}>
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建分类"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
