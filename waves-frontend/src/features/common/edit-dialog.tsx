import { useEffect, useState, type ReactNode } from "react"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Button } from "@/components/ui/button"
import { ApiError } from "@/lib/api/client"

export interface EditDialogFieldSpec {
  name: string
  label: string
  type?: "text" | "number"
  required?: boolean
  placeholder?: string
  step?: string
  min?: string | number
}

interface EditDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  title: string
  description?: string
  defaultValues: Record<string, unknown>
  fields: EditDialogFieldSpec[]
  onSubmit: (values: Record<string, unknown>) => Promise<void>
  submitLabel?: string
  renderField: (
    field: EditDialogFieldSpec,
    value: string,
    onChange: (v: string) => void,
  ) => ReactNode
}

export function EditDialog({
  open,
  onOpenChange,
  title,
  description,
  defaultValues,
  fields,
  onSubmit,
  submitLabel = "保存",
  renderField,
}: EditDialogProps) {
  const [values, setValues] = useState<Record<string, string>>({})
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      const init: Record<string, string> = {}
      for (const f of fields) {
        const raw = defaultValues[f.name]
        init[f.name] = raw === undefined || raw === null ? "" : String(raw)
      }
      setValues(init)
      setSubmitError(null)
    }
  }, [open, defaultValues, fields])

  function handleChange(name: string, v: string) {
    setValues((prev) => ({ ...prev, [name]: v }))
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSubmitError(null)
    const payload: Record<string, unknown> = {}
    for (const f of fields) {
      const v = values[f.name] ?? ""
      payload[f.name] = f.type === "number" ? (v === "" ? undefined : Number(v)) : v
    }
    try {
      await onSubmit(payload)
      onOpenChange(false)
    } catch (err) {
      setSubmitError(
        err instanceof ApiError || err instanceof Error ? err.message : String(err),
      )
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          {description && <DialogDescription>{description}</DialogDescription>}
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          {fields.map((f) => (
            <div key={f.name}>
              {renderField(f, values[f.name] ?? "", (v) => handleChange(f.name, v))}
            </div>
          ))}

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
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中…" : submitLabel}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
