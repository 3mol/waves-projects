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
import { Label } from "@/components/ui/label"
import { ApiError } from "@/lib/api/client"
import { createRole, updateRole } from "@/lib/api/iam"
import {
  CreateRoleFormSchema,
  type RoleDto,
  type RoleStatus,
  UpdateRoleFormSchema,
} from "@/lib/schemas/iam"
import { cn } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function CreateRoleDialog({
  open,
  onOpenChange,
  onCreatedAndConfigure,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  onCreatedAndConfigure?: (role: RoleDto) => void
}) {
  const queryClient = useQueryClient()
  const [roleCode, setRoleCode] = useState("")
  const [roleName, setRoleName] = useState("")
  const [description, setDescription] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  function resetForm() {
    setRoleCode("")
    setRoleName("")
    setDescription("")
    setErrorMsg(null)
  }

  async function submitRole(configureAfterCreate: boolean) {
    setErrorMsg(null)
    const parsed = CreateRoleFormSchema.safeParse({
      roleCode,
      roleName,
      description: description.trim() || undefined,
    })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      const created = await createRole(parsed.data)
      toast.success(`角色「${created.roleName}（${created.roleCode}）」已创建`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "roles"] })
      resetForm()
      onOpenChange(false)
      if (configureAfterCreate) {
        onCreatedAndConfigure?.(created)
      }
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "创建角色失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!submitting && !next) resetForm()
        if (!submitting) onOpenChange(next)
      }}
    >
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>新建自定义角色</DialogTitle>
          <DialogDescription>创建角色后可通过权限树配置精细的接口与操作权限。</DialogDescription>
        </DialogHeader>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            submitRole(true)
          }}
          className="space-y-4"
        >
          <div className="space-y-1.5">
            <Label htmlFor="create-role-code">角色编码</Label>
            <Input
              id="create-role-code"
              placeholder="如 WAREHOUSE_MANAGER（将自动转大写）"
              value={roleCode}
              onChange={(e) => setRoleCode(e.target.value)}
              disabled={submitting}
              className="font-mono"
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="create-role-name">角色名称</Label>
            <Input
              id="create-role-name"
              placeholder="如 仓储主管"
              value={roleName}
              onChange={(e) => setRoleName(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="create-role-desc">角色说明</Label>
            <Input
              id="create-role-desc"
              placeholder="可选，描述该角色适用岗位或权限范围"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              disabled={submitting}
            />
          </div>
          {errorMsg ? (
            <div className="bg-destructive/10 text-destructive rounded-md px-3 py-2 text-xs font-medium">
              {errorMsg}
            </div>
          ) : null}
          <DialogFooter className="gap-2">
            <Button
              type="button"
              variant="outline"
              disabled={submitting}
              onClick={() => onOpenChange(false)}
            >
              取消
            </Button>
            <Button
              type="button"
              variant="outline"
              disabled={submitting}
              onClick={() => submitRole(false)}
            >
              仅创建
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "创建中…" : "创建并配置权限"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function EditRoleDialog({
  role,
  open,
  onOpenChange,
}: {
  role: RoleDto | null
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const [roleName, setRoleName] = useState("")
  const [description, setDescription] = useState("")
  const [status, setStatus] = useState<RoleStatus>("ACTIVE")
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  useEffect(() => {
    if (open && role) {
      setRoleName(role.roleName)
      setDescription(role.description ?? "")
      setStatus(role.status)
      setErrorMsg(null)
    }
  }, [open, role])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!role) return
    setErrorMsg(null)
    const parsed = UpdateRoleFormSchema.safeParse({
      roleName,
      description: description.trim() || undefined,
      status: role.builtIn ? role.status : status,
    })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      await updateRole(role.roleCode, parsed.data)
      toast.success(`角色「${role.roleCode}」已更新`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "roles"] })
      onOpenChange(false)
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "更新角色失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={(next) => !submitting && onOpenChange(next)}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>编辑角色</DialogTitle>
          <DialogDescription>
            {role ? `角色编码：${role.roleCode}${role.builtIn ? "（内置角色）" : ""}` : ""}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="edit-role-name">角色名称</Label>
            <Input
              id="edit-role-name"
              value={roleName}
              onChange={(e) => setRoleName(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="edit-role-desc">角色说明</Label>
            <Input
              id="edit-role-desc"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="space-y-1.5">
            <Label>状态</Label>
            <div className="flex gap-2">
              {(["ACTIVE", "DISABLED"] as const).map((opt) => (
                <button
                  key={opt}
                  type="button"
                  disabled={submitting || Boolean(role?.builtIn)}
                  onClick={() => setStatus(opt)}
                  className={cn(
                    "rounded-lg border px-3 py-1.5 text-xs font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50",
                    status === opt
                      ? "border-primary bg-primary/10 text-primary font-semibold"
                      : "text-muted-foreground hover:text-foreground",
                  )}
                >
                  {opt === "ACTIVE" ? "启用" : "禁用"}
                </button>
              ))}
            </div>
            {role?.builtIn ? (
              <p className="text-muted-foreground text-xs">内置角色状态受保护，不可禁用。</p>
            ) : null}
          </div>
          {errorMsg ? (
            <div className="bg-destructive/10 text-destructive rounded-md px-3 py-2 text-xs font-medium">
              {errorMsg}
            </div>
          ) : null}
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              disabled={submitting}
              onClick={() => onOpenChange(false)}
            >
              取消
            </Button>
            <Button type="submit" disabled={submitting}>
              {submitting ? "保存中…" : "保存"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
