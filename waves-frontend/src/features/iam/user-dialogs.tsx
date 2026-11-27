import { usePermission } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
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
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { ConfirmActionButton } from "@/features/common/b2"
import { fetchMe } from "@/lib/api/auth"
import { ApiError } from "@/lib/api/client"
import {
  createUser,
  kickAllUserSessions,
  kickUserSession,
  resetUserPassword,
  updateUser,
  updateUserRoles,
} from "@/lib/api/iam"
import { setAuthUser, useAuth } from "@/lib/auth/auth-store"
import { useRoleList, useUserSessions } from "@/lib/queries/use-iam"
import {
  CreateUserFormSchema,
  ResetPasswordFormSchema,
  UpdateUserFormSchema,
  type UserSummary,
} from "@/lib/schemas/iam"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Loader2Icon, MonitorSmartphoneIcon, RefreshCwIcon, Trash2Icon } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"

export function CreateUserDialog({
  open,
  onOpenChange,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const canReadRoles = usePermission("iam:role:read")
  const rolesQuery = useRoleList(open && canReadRoles)

  const [username, setUsername] = useState("")
  const [displayName, setDisplayName] = useState("")
  const [password, setPassword] = useState("")
  const [selectedRoles, setSelectedRoles] = useState<string[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  function resetForm() {
    setUsername("")
    setDisplayName("")
    setPassword("")
    setSelectedRoles([])
    setErrorMsg(null)
  }

  function toggleRole(roleCode: string, checked: boolean) {
    setSelectedRoles((prev) =>
      checked
        ? prev.includes(roleCode)
          ? prev
          : [...prev, roleCode]
        : prev.filter((c) => c !== roleCode),
    )
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setErrorMsg(null)
    const parsed = CreateUserFormSchema.safeParse({
      username,
      displayName,
      password,
      roleCodes: selectedRoles,
    })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      const created = await createUser(parsed.data)
      toast.success(`用户「${created.username}」已创建`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "users"] })
      resetForm()
      onOpenChange(false)
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "创建用户失败")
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
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>新建用户</DialogTitle>
          <DialogDescription>创建系统登录账号并分配初始角色。</DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor="create-username">用户名</Label>
              <Input
                id="create-username"
                placeholder="2-64 位，如 warehouse_op"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                disabled={submitting}
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="create-display-name">显示名称</Label>
              <Input
                id="create-display-name"
                placeholder="如 张三"
                value={displayName}
                onChange={(e) => setDisplayName(e.target.value)}
                disabled={submitting}
              />
            </div>
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="create-password">初始密码</Label>
            <Input
              id="create-password"
              type="password"
              autoComplete="new-password"
              placeholder="至少 6 位密码"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="space-y-2">
            <Label>分配角色</Label>
            {!canReadRoles ? (
              <p className="text-muted-foreground rounded-lg border px-3 py-2 text-xs">
                当前账号无角色列表读取权限，创建后可由角色管理员分配角色。
              </p>
            ) : rolesQuery.isLoading ? (
              <div className="text-muted-foreground flex items-center gap-2 text-xs">
                <Loader2Icon className="size-3.5 animate-spin" /> 加载角色列表…
              </div>
            ) : (
              <div className="grid max-h-44 grid-cols-1 gap-2 overflow-y-auto rounded-lg border p-2.5 sm:grid-cols-2">
                {(rolesQuery.data ?? []).map((role) => {
                  const checked = selectedRoles.includes(role.roleCode)
                  const checkboxId = `create-user-role-${role.roleCode}`
                  return (
                    <label
                      key={role.roleCode}
                      htmlFor={checkboxId}
                      className="hover:bg-muted/50 flex cursor-pointer items-start gap-2 rounded-md border px-2.5 py-2 text-xs"
                    >
                      <Checkbox
                        id={checkboxId}
                        checked={checked}
                        disabled={submitting}
                        onCheckedChange={(v) => toggleRole(role.roleCode, v === true)}
                        className="mt-0.5"
                      />
                      <span className="min-w-0 flex-1">
                        <span className="flex items-center gap-1 font-medium">
                          <span className="truncate">{role.roleName}</span>
                          {role.status === "DISABLED" ? (
                            <Badge variant="outline" className="px-1 py-0 text-[10px] text-red-600">
                              禁用
                            </Badge>
                          ) : null}
                        </span>
                        <span className="text-muted-foreground block font-mono text-[11px]">
                          {role.roleCode}
                        </span>
                      </span>
                    </label>
                  )
                })}
              </div>
            )}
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
              {submitting ? "创建中…" : "确认创建"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function EditUserDialog({
  user,
  open,
  onOpenChange,
}: {
  user: UserSummary | null
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const { user: currentUser } = useAuth()
  const [displayName, setDisplayName] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  useEffect(() => {
    if (open && user) {
      setDisplayName(user.displayName)
      setErrorMsg(null)
    }
  }, [open, user])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!user) return
    setErrorMsg(null)
    const parsed = UpdateUserFormSchema.safeParse({ displayName })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      await updateUser(user.userCode, parsed.data)
      toast.success(`用户「${user.username}」资料已更新`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "users"] })
      if (currentUser?.userCode === user.userCode) {
        fetchMe(true)
          .then(setAuthUser)
          .catch(() => {})
      }
      onOpenChange(false)
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "更新资料失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={(next) => !submitting && onOpenChange(next)}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>编辑用户资料</DialogTitle>
          <DialogDescription>
            {user ? `${user.username}（${user.userCode}）` : ""}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="edit-display-name">显示名称</Label>
            <Input
              id="edit-display-name"
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
              disabled={submitting}
            />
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

export function AssignRolesDialog({
  user,
  open,
  onOpenChange,
}: {
  user: UserSummary | null
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const { user: currentUser } = useAuth()
  const canReadRoles = usePermission("iam:role:read")
  const rolesQuery = useRoleList(open && canReadRoles)
  const [selectedRoles, setSelectedRoles] = useState<string[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  useEffect(() => {
    if (open && user) {
      setSelectedRoles(user.roleCodes)
      setErrorMsg(null)
    }
  }, [open, user])

  function toggleRole(roleCode: string, checked: boolean) {
    setSelectedRoles((prev) =>
      checked
        ? prev.includes(roleCode)
          ? prev
          : [...prev, roleCode]
        : prev.filter((c) => c !== roleCode),
    )
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!user) return
    setErrorMsg(null)
    setSubmitting(true)
    try {
      await updateUserRoles(user.userCode, selectedRoles)
      toast.success(`已更新「${user.username}」的角色分配，在线会话权限实时生效`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "users"] })
      if (currentUser?.userCode === user.userCode) {
        fetchMe(true)
          .then(setAuthUser)
          .catch(() => {})
      }
      onOpenChange(false)
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "分配角色失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={(next) => !submitting && onOpenChange(next)}>
      <DialogContent className="sm:max-w-lg">
        <DialogHeader>
          <DialogTitle>分配角色</DialogTitle>
          <DialogDescription>
            {user ? `为用户「${user.displayName}（@${user.username}）」分配角色。` : ""}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          {!canReadRoles ? (
            <div className="text-muted-foreground rounded-lg border p-4 text-xs">
              当前账号缺少 <span className="font-mono">iam:role:read</span> 权限，无法拉取角色列表。
            </div>
          ) : rolesQuery.isLoading ? (
            <div className="text-muted-foreground flex items-center gap-2 py-4 text-sm">
              <Loader2Icon className="size-4 animate-spin" /> 加载角色列表…
            </div>
          ) : (
            <div className="grid max-h-64 grid-cols-1 gap-2 overflow-y-auto rounded-lg border p-3 sm:grid-cols-2">
              {(rolesQuery.data ?? []).map((role) => {
                const checked = selectedRoles.includes(role.roleCode)
                const checkboxId = `assign-role-${role.roleCode}`
                return (
                  <label
                    key={role.roleCode}
                    htmlFor={checkboxId}
                    className="hover:bg-muted/50 flex cursor-pointer items-start gap-2.5 rounded-lg border px-3 py-2 text-xs"
                  >
                    <Checkbox
                      id={checkboxId}
                      checked={checked}
                      disabled={submitting}
                      onCheckedChange={(v) => toggleRole(role.roleCode, v === true)}
                      className="mt-0.5"
                    />
                    <span className="min-w-0 flex-1 space-y-0.5">
                      <span className="flex items-center gap-1.5 font-medium">
                        <span className="truncate">{role.roleName}</span>
                        {role.builtIn ? (
                          <Badge variant="secondary" className="px-1.5 py-0 text-[10px]">
                            内置
                          </Badge>
                        ) : null}
                        {role.status === "DISABLED" ? (
                          <Badge variant="outline" className="px-1 py-0 text-[10px] text-red-600">
                            禁用
                          </Badge>
                        ) : null}
                      </span>
                      <span className="text-muted-foreground block font-mono text-[11px]">
                        {role.roleCode}
                      </span>
                      {role.description ? (
                        <span className="text-muted-foreground block truncate text-[11px]">
                          {role.description}
                        </span>
                      ) : null}
                    </span>
                  </label>
                )
              })}
            </div>
          )}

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
            <Button type="submit" disabled={submitting || !canReadRoles}>
              {submitting ? "保存中…" : "保存角色"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function ResetPasswordDialog({
  user,
  open,
  onOpenChange,
}: {
  user: UserSummary | null
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const [newPassword, setNewPassword] = useState("")
  const [confirmPassword, setConfirmPassword] = useState("")
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  useEffect(() => {
    if (open) {
      setNewPassword("")
      setConfirmPassword("")
      setErrorMsg(null)
    }
  }, [open])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!user) return
    setErrorMsg(null)
    const parsed = ResetPasswordFormSchema.safeParse({ newPassword, confirmPassword })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      await resetUserPassword(user.userCode, parsed.data.newPassword)
      toast.success(`已重置「${user.username}」的密码，该用户在线会话已下线`)
      onOpenChange(false)
    } catch (err) {
      setErrorMsg(err instanceof ApiError ? err.message : "重置密码失败")
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={(next) => !submitting && onOpenChange(next)}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>重置用户密码</DialogTitle>
          <DialogDescription>
            {user
              ? `重置「${user.displayName}（@${user.username}）」的密码后，该用户所有在线会话将立即下线。`
              : ""}
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={handleSubmit} className="space-y-4">
          <div className="space-y-1.5">
            <Label htmlFor="reset-new-password">新密码</Label>
            <Input
              id="reset-new-password"
              type="password"
              autoComplete="new-password"
              placeholder="至少 6 位"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              disabled={submitting}
            />
          </div>
          <div className="space-y-1.5">
            <Label htmlFor="reset-confirm-password">确认新密码</Label>
            <Input
              id="reset-confirm-password"
              type="password"
              autoComplete="new-password"
              value={confirmPassword}
              onChange={(e) => setConfirmPassword(e.target.value)}
              disabled={submitting}
            />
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
              {submitting ? "重置中…" : "确认重置"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}

export function UserSessionsDialog({
  user,
  isSelf,
  open,
  onOpenChange,
}: {
  user: UserSummary | null
  isSelf: boolean
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const sessionsQuery = useUserSessions(user?.userCode, open)
  const [kickingId, setKickingId] = useState<string | null>(null)
  const [kickingAll, setKickingAll] = useState(false)

  const sessions = sessionsQuery.data ?? []

  async function handleKickOne(sessionId: string) {
    if (!user) return
    setKickingId(sessionId)
    try {
      await kickUserSession(user.userCode, sessionId)
      toast.success("已将该会话踢下线")
      await queryClient.invalidateQueries({ queryKey: ["iam", "sessions", user.userCode] })
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "踢下线失败")
    } finally {
      setKickingId(null)
    }
  }

  async function handleKickAll() {
    if (!user) return
    setKickingAll(true)
    try {
      await kickAllUserSessions(user.userCode)
      toast.success(`已将「${user.username}」全部会话踢下线`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "sessions", user.userCode] })
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "全部踢下线失败")
    } finally {
      setKickingAll(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[85vh] flex-col sm:max-w-3xl">
        <DialogHeader>
          <div className="flex flex-wrap items-center justify-between gap-2 pr-6">
            <div>
              <DialogTitle className="flex items-center gap-2">
                <MonitorSmartphoneIcon className="size-4" />
                在线会话管理
              </DialogTitle>
              <DialogDescription className="mt-1">
                {user ? `${user.displayName}（@${user.username} · ${user.userCode}）` : ""}
              </DialogDescription>
            </div>
            <div className="flex items-center gap-2">
              <Button
                type="button"
                size="sm"
                variant="outline"
                onClick={() => sessionsQuery.refetch()}
                disabled={sessionsQuery.isFetching}
              >
                <RefreshCwIcon
                  className={
                    sessionsQuery.isFetching ? "mr-1.5 size-3.5 animate-spin" : "mr-1.5 size-3.5"
                  }
                />
                刷新
              </Button>
              <ConfirmActionButton
                label="全部踢下线"
                pending={kickingAll}
                disabled={isSelf || sessions.length === 0}
                confirmTitle="确认全部踢下线？"
                confirmDescription={`将立即注销「${user?.username ?? ""}」的全部 ${sessions.length} 个在线会话。`}
                onConfirm={handleKickAll}
              />
            </div>
          </div>
          {isSelf ? (
            <p className="text-muted-foreground mt-1 text-xs">
              提示：为避免误锁定自己，不支持在会话列表踢掉当前正在使用的会话或全部踢下线。
            </p>
          ) : null}
        </DialogHeader>

        <div className="flex-1 overflow-y-auto">
          {sessionsQuery.isLoading ? (
            <div className="text-muted-foreground flex items-center gap-2 py-8 text-sm">
              <Loader2Icon className="size-4 animate-spin" /> 正在查询在线会话…
            </div>
          ) : sessionsQuery.error ? (
            <div className="text-destructive rounded-lg border p-4 text-sm">
              加载失败：{(sessionsQuery.error as Error).message}
            </div>
          ) : sessions.length === 0 ? (
            <div className="text-muted-foreground rounded-lg border p-8 text-center text-sm">
              当前暂无在线会话
            </div>
          ) : (
            <div className="space-y-2.5">
              {sessions.map((session) => (
                <div
                  key={session.sessionId}
                  className="flex flex-wrap items-center justify-between gap-3 rounded-lg border px-4 py-3 text-xs"
                >
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="font-mono font-semibold" title={session.sessionId}>
                        #{session.sessionId.slice(0, 8)}
                      </span>
                      {session.current ? (
                        <Badge className="bg-emerald-50 text-emerald-700 hover:bg-emerald-50">
                          当前会话
                        </Badge>
                      ) : null}
                      {session.ip ? (
                        <span className="text-muted-foreground font-mono">IP: {session.ip}</span>
                      ) : null}
                    </div>
                    {session.userAgent ? (
                      <div className="text-muted-foreground truncate" title={session.userAgent}>
                        UA: {session.userAgent}
                      </div>
                    ) : null}
                    <div className="text-muted-foreground flex flex-wrap gap-x-4 gap-y-1 font-mono text-[11px]">
                      <span>登录：{formatDateTime(session.loginAt)}</span>
                      <span>最近活跃：{formatDateTime(session.lastActiveAt)}</span>
                      <span>最长有效期：{formatDateTime(session.maxExpireAt)}</span>
                    </div>
                  </div>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    disabled={session.current || kickingId === session.sessionId}
                    title={session.current ? "当前登录会话不可踢下线" : "踢掉该会话"}
                    className="text-destructive hover:bg-destructive/10 hover:text-destructive shrink-0"
                    onClick={() => handleKickOne(session.sessionId)}
                  >
                    <Trash2Icon className="mr-1 size-3.5" />
                    {kickingId === session.sessionId ? "处理中…" : "踢下线"}
                  </Button>
                </div>
              ))}
            </div>
          )}
        </div>
      </DialogContent>
    </Dialog>
  )
}
