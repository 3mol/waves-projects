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
import type { DeadLetterRecord } from "@/lib/schemas/ops"
import { useEffect, useState } from "react"

export interface IgnoreDltDialogProps {
  record: DeadLetterRecord | null
  open: boolean
  onOpenChange: (open: boolean) => void
  pending?: boolean
  onConfirm: (note: string) => void | Promise<void>
}

export function IgnoreDltDialog({
  record,
  open,
  onOpenChange,
  pending = false,
  onConfirm,
}: IgnoreDltDialogProps) {
  const [note, setNote] = useState("")

  useEffect(() => {
    if (open) {
      setNote(record?.resolutionNote ?? "")
    }
  }, [open, record])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    await onConfirm(note.trim())
  }

  return (
    <Dialog open={open} onOpenChange={(o) => !pending && onOpenChange(o)}>
      <DialogContent className="max-w-md">
        <form onSubmit={handleSubmit} className="space-y-4">
          <DialogHeader>
            <DialogTitle>确认忽略死信 #{record?.id}？</DialogTitle>
            <DialogDescription>
              标记为「已忽略」后，该死信记录将被归档封存，且后端将禁止再次重放，请确认已核实根因或为无效脏数据。
            </DialogDescription>
          </DialogHeader>

          <div className="space-y-1.5">
            <Label htmlFor="dlt-ignore-note">处理备注（可选，最多 500 字）</Label>
            <textarea
              id="dlt-ignore-note"
              value={note}
              onChange={(e) => setNote(e.target.value)}
              maxLength={500}
              rows={3}
              placeholder="例如：测试脏数据已人工补单 / 上游重复废弃单据"
              className="border-input bg-background placeholder:text-muted-foreground focus-visible:ring-ring w-full rounded-md border px-3 py-2 text-xs shadow-xs focus-visible:ring-1 focus-visible:outline-none"
            />
          </div>

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={pending}
              onClick={() => onOpenChange(false)}
            >
              取消
            </Button>
            <Button type="submit" variant="destructive" disabled={pending}>
              {pending ? "提交中…" : "确认忽略"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
