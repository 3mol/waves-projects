import { useState, type ReactNode } from "react"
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
  onSuccess?: () => void
  submitLabel?: string
  renderField: (field: EditDialogFieldSpec) => ReactNode
}

export function EditDialog({
  open,
  onOpenChange,
  title,
  description,
  fields,
  onSubmit,
  onSuccess,
  submitLabel = "保存",
  renderField,
}: EditDialogProps) {
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState<string | null>(null)

  function handleOpenChange(next: boolean) {
    if (next) {
      setSubmitError(null)
    }
    onOpenChange(next)
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSubmitError(null)

    const form = e.target as HTMLFormElement
    const formData = new FormData(form)
    const values: Record<string, unknown> = {}
    for (const field of fields) {
      const raw = formData.get(field.name)
      if (field.type === "number") {
        values[field.name] = raw === "" || raw === null ? undefined : Number(raw)
      } else {
        values[field.name] = raw ?? ""
      }
    }

    try {
      await onSubmit(values)
      onSuccess?.()
      onOpenChange(false)
    } catch (err) {
      setSubmitError(err instanceof ApiError || err instanceof Error ? err.message : String(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{title}</DialogTitle>
          {description && <DialogDescription>{description}</DialogDescription>}
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          {fields.map((f) => (
            <div key={f.name}>{renderField(f)}</div>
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
