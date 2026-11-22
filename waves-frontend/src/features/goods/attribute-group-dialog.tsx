import { Field } from "@/components/form/field"
import { type ComboboxOption, MultiCombobox } from "@/components/form/multi-combobox"
import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { ApiError } from "@/lib/api/client"
import { useEffect, useState } from "react"

export interface AttributeGroupItemValue {
  attributeCode: string
  required: boolean
}

interface AttributeGroupDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  showCode?: boolean
  defaultCode?: string
  defaultName: string
  defaultItems: AttributeGroupItemValue[]
  attributeOptions: ComboboxOption[]
  onSubmit: (code: string, name: string, items: AttributeGroupItemValue[]) => Promise<void>
  submitLabel?: string
}

export function AttributeGroupDialog({
  open,
  onOpenChange,
  title,
  description,
  showCode,
  defaultCode = "",
  defaultName,
  defaultItems,
  attributeOptions,
  onSubmit,
  submitLabel = "保存",
}: AttributeGroupDialogProps) {
  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [items, setItems] = useState<AttributeGroupItemValue[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setCode(defaultCode)
      setName(defaultName)
      setItems(defaultItems)
      setSubmitError(null)
    }
  }, [open, defaultCode, defaultName, defaultItems])

  function toggleRequired(attrCode: string) {
    setItems((prev) =>
      prev.map((it) => (it.attributeCode === attrCode ? { ...it, required: !it.required } : it)),
    )
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSubmitError(null)
    try {
      await onSubmit(code, name, items)
      onOpenChange(false)
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  const memberCodes = items.map((it) => it.attributeCode)

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90vh] max-w-lg overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          {description && <DialogDescription>{description}</DialogDescription>}
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          {showCode && (
            <Field id="groupCode" label="属性组编码" required value={code} onChange={setCode} />
          )}
          <Field id="name" label="属性组名称" required value={name} onChange={setName} />

          <div className="space-y-1.5">
            <span className="text-sm font-medium">属性成员</span>
            <MultiCombobox
              options={attributeOptions}
              value={memberCodes}
              onChange={(codes) => {
                const set = new Set(codes)
                const kept = items.filter((it) => set.has(it.attributeCode))
                const added = codes
                  .filter((c) => !kept.find((it) => it.attributeCode === c))
                  .map((c) => ({ attributeCode: c, required: false }))
                setItems([...kept, ...added])
              }}
              placeholder="选择属性成员"
              emptyText="无可用属性（请先在「属性定义」创建）"
            />
          </div>

          {items.length > 0 && (
            <div className="space-y-1.5">
              <span className="text-sm font-medium">必填项</span>
              <div className="max-h-56 space-y-1.5 overflow-y-auto rounded-md border p-3">
                {items.map((it) => {
                  const opt = attributeOptions.find((o) => o.value === it.attributeCode)
                  return (
                    <div key={it.attributeCode} className="flex items-center gap-2 text-sm">
                      <Checkbox
                        checked={it.required}
                        onCheckedChange={() => toggleRequired(it.attributeCode)}
                      />
                      <span className="flex-1">{opt?.label ?? it.attributeCode}</span>
                      <span className="text-muted-foreground font-mono text-xs">
                        {it.attributeCode}
                      </span>
                    </div>
                  )
                })}
              </div>
            </div>
          )}

          {submitError && <p className="text-destructive text-sm">{submitError}</p>}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => onOpenChange(false)}
              disabled={submitting}
            >
              取消
            </Button>
            <Button
              type="submit"
              disabled={submitting || !name.trim() || (showCode && !code.trim())}
            >
              {submitting ? "保存中…" : submitLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
