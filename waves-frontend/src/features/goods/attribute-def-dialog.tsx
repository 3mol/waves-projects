import { Combobox, type ComboboxOption } from "@/components/form/combobox"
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
import { Input } from "@/components/ui/input"
import { ApiError } from "@/lib/api/client"
import { createAttributeDef, updateAttributeDefByCode } from "@/lib/api/goods"
import { type AttributeValueType, AttributeValueTypeLabels } from "@/lib/schemas/common"
import type { AttributeDefResponse } from "@/lib/schemas/goods"
import { useQueryClient } from "@tanstack/react-query"
import { PlusIcon, XIcon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

const VALUE_TYPE_OPTIONS: ComboboxOption[] = (["TEXT", "NUMBER", "ENUM"] as const).map((v) => ({
  value: v,
  label: AttributeValueTypeLabels[v],
}))

function splitOptionTokens(raw: string): string[] {
  return raw
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter(Boolean)
}

export function AttributeDefDialog({
  open,
  onOpenChange,
  initial,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  initial: AttributeDefResponse | null
}) {
  const isEdit = initial !== null
  const queryClient = useQueryClient()

  const [code, setCode] = useState("")
  const [name, setName] = useState("")
  const [valueType, setValueType] = useState<AttributeValueType>("TEXT")
  const [unit, setUnit] = useState("")
  const [options, setOptions] = useState<string[]>([])
  const [draftOption, setDraftOption] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    setError(null)
    setDraftOption("")
    if (initial) {
      setCode(initial.code)
      setName(initial.name)
      setValueType(initial.valueType)
      setUnit(initial.unit)
      setOptions(initial.options)
    } else {
      setCode("")
      setName("")
      setValueType("TEXT")
      setUnit("")
      setOptions([])
    }
  }, [open, initial])

  function addOptionsFromInput(raw = draftOption) {
    const tokens = splitOptionTokens(raw)
    if (tokens.length === 0) return
    setOptions((prev) => {
      const seen = new Set(prev)
      const next = [...prev]
      for (const token of tokens) {
        if (!seen.has(token)) {
          seen.add(token)
          next.push(token)
        }
      }
      return next
    })
    setDraftOption("")
  }

  function removeOption(token: string) {
    setOptions((prev) => prev.filter((item) => item !== token))
  }

  const valid = (isEdit || code.trim() !== "") && name.trim() !== ""

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!valid) return
    const pendingTokens = draftOption.trim() ? splitOptionTokens(draftOption) : []
    const finalOptions =
      valueType === "ENUM" ? Array.from(new Set([...options, ...pendingTokens])) : []

    setSubmitting(true)
    setError(null)
    try {
      if (isEdit && initial) {
        await updateAttributeDefByCode(initial.code, {
          name: name.trim(),
          valueType,
          unit: unit.trim(),
          options: finalOptions,
        })
        toast.success(`属性 ${initial.code} 已更新`)
      } else {
        await createAttributeDef({
          code: code.trim(),
          name: name.trim(),
          valueType,
          unit: unit.trim(),
          options: finalOptions,
        })
        toast.success(`属性 ${code.trim()} 已创建`)
      }
      onOpenChange(false)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["attr-def"] }),
        queryClient.invalidateQueries({ queryKey: ["attr-group"] }),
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
      <DialogContent className="max-h-[90vh] max-w-lg overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{isEdit ? `编辑属性 · ${initial?.code}` : "新建属性"}</DialogTitle>
          <DialogDescription>
            {isEdit
              ? "调整属性名称、值类型与枚举选项（编码不可修改）"
              : "定义商品与 SKU 可绑定的标准属性"}
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-2 gap-4">
            <Field
              id="attr-def-code"
              label="属性编码"
              required
              disabled={isEdit}
              value={code}
              onChange={setCode}
              placeholder="COLOR"
            />
            <Field
              id="attr-def-name"
              label="属性名称"
              required
              value={name}
              onChange={setName}
              placeholder="颜色"
            />
          </div>

          <div className="grid grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <span className="text-sm font-medium">值类型</span>
              <Combobox
                options={VALUE_TYPE_OPTIONS}
                value={valueType}
                onChange={(v) => setValueType(v as AttributeValueType)}
                placeholder="选择值类型"
              />
            </div>
            <Field
              id="attr-def-unit"
              label="单位（可选）"
              value={unit}
              onChange={setUnit}
              placeholder="cm / g / 件"
            />
          </div>

          {valueType === "ENUM" && (
            <div className="space-y-2">
              <span className="text-sm font-medium">枚举选项</span>
              <div className="flex gap-2">
                <Input
                  value={draftOption}
                  onChange={(e) => setDraftOption(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault()
                      e.stopPropagation()
                      addOptionsFromInput()
                    }
                  }}
                  placeholder="输入选项后回车或点添加（支持粘贴逗号分隔）"
                />
                <Button
                  type="button"
                  variant="outline"
                  onClick={() => addOptionsFromInput()}
                  disabled={!draftOption.trim()}
                >
                  <PlusIcon className="size-4" />
                  添加
                </Button>
              </div>
              {options.length > 0 ? (
                <div className="flex flex-wrap gap-1.5 rounded-md border p-2.5">
                  {options.map((opt) => (
                    <span
                      key={opt}
                      className="bg-muted inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-medium"
                    >
                      {opt}
                      <button
                        type="button"
                        aria-label={`移除 ${opt}`}
                        onClick={() => removeOption(opt)}
                        className="text-muted-foreground hover:text-foreground rounded-full"
                      >
                        <XIcon className="size-3" />
                      </button>
                    </span>
                  ))}
                </div>
              ) : (
                <p className="text-muted-foreground text-xs">暂无枚举选项，留空则不限制输入值</p>
              )}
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
            <Button type="submit" disabled={submitting || !valid}>
              {submitting ? "保存中…" : isEdit ? "保存修改" : "创建属性"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
