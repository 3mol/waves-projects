import { PermissionGate, usePermission } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Input } from "@/components/ui/input"
import {
  B2Badge,
  B2PageHeader,
  B2Table,
  ConfirmActionButton,
  FilterChips,
  auditTimeColumn,
} from "@/features/common/b2"
import {
  AssignRolesDialog,
  CreateUserDialog,
  EditUserDialog,
  ResetPasswordDialog,
  UserSessionsDialog,
} from "@/features/iam/user-dialogs"
import { ApiError } from "@/lib/api/client"
import { unlockUserLogin, updateUserStatus } from "@/lib/api/iam"
import { hasPermission, initAuth, useAuth } from "@/lib/auth/auth-store"
import { useRoleList, useUserList } from "@/lib/queries/use-iam"
import { type UserStatus, UserStatusLabels, type UserSummary } from "@/lib/schemas/iam"
import { formatDateTime } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, redirect } from "@tanstack/react-router"
import { PlusIcon, SearchIcon, XIcon } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/system/users/")({
  beforeLoad: async () => {
    const user = await initAuth()
    if (!hasPermission("iam:user:read", user)) {
      throw redirect({ to: "/403" })
    }
  },
  component: UsersPage,
})

const STATUS_FILTERS: { label: string; value?: UserStatus }[] = [
  { label: "全部状态" },
  { label: "启用", value: "ACTIVE" },
  { label: "禁用", value: "DISABLED" },
]

function UsersPage() {
  const queryClient = useQueryClient()
  const { user: currentUser } = useAuth()
  const canReadRoles = usePermission("iam:role:read")

  const [keywordInput, setKeywordInput] = useState("")
  const [appliedKeyword, setAppliedKeyword] = useState("")
  const [statusIdx, setStatusIdx] = useState(0)
  const statusFilter = STATUS_FILTERS[statusIdx]?.value

  const { content, pagination, isLoading, error, setPage } = useUserList(
    appliedKeyword,
    statusFilter,
  )
  const rolesQuery = useRoleList(canReadRoles)
  const roleNameMap = useMemo(
    () => new Map((rolesQuery.data ?? []).map((r) => [r.roleCode, r.roleName])),
    [rolesQuery.data],
  )

  const [createOpen, setCreateOpen] = useState(false)
  const [editUser, setEditUser] = useState<UserSummary | null>(null)
  const [rolesUser, setRolesUser] = useState<UserSummary | null>(null)
  const [resetPwdUser, setResetPwdUser] = useState<UserSummary | null>(null)
  const [sessionsUser, setSessionsUser] = useState<UserSummary | null>(null)
  const [pendingActionKey, setPendingActionKey] = useState<string | null>(null)

  function handleSearchSubmit(e: React.FormEvent) {
    e.preventDefault()
    setAppliedKeyword(keywordInput.trim())
    setPage(0)
  }

  function handleClearSearch() {
    setKeywordInput("")
    setAppliedKeyword("")
    setPage(0)
  }

  function handleStatusChange(idx: number) {
    setStatusIdx(idx)
    setPage(0)
  }

  async function handleToggleStatus(target: UserSummary, nextStatus: UserStatus) {
    const key = `status:${target.userCode}`
    setPendingActionKey(key)
    try {
      await updateUserStatus(target.userCode, nextStatus)
      toast.success(
        nextStatus === "DISABLED"
          ? `已禁用账号「${target.username}」并下线其所有会话`
          : `已启用账号「${target.username}」`,
      )
      await queryClient.invalidateQueries({ queryKey: ["iam", "users"] })
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "状态更新失败")
    } finally {
      setPendingActionKey(null)
    }
  }

  async function handleUnlockLogin(target: UserSummary) {
    const key = `unlock:${target.userCode}`
    setPendingActionKey(key)
    try {
      await unlockUserLogin(target.userCode)
      toast.success(`已解除账号「${target.username}」的登录锁定`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "users"] })
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "解锁失败")
    } finally {
      setPendingActionKey(null)
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="用户管理"
        actions={
          <PermissionGate permission="iam:user:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              <PlusIcon className="mr-1 size-4" />
              新建用户
            </Button>
          </PermissionGate>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <form onSubmit={handleSearchSubmit} className="flex items-center gap-2">
          <div className="relative w-72">
            <SearchIcon className="text-muted-foreground pointer-events-none absolute top-2.5 left-2.5 size-4" />
            <Input
              value={keywordInput}
              onChange={(e) => setKeywordInput(e.target.value)}
              placeholder="搜索用户名、显示名或用户编码…"
              className="h-9 pr-8 pl-8 text-xs"
            />
            {keywordInput ? (
              <button
                type="button"
                aria-label="清空搜索"
                onClick={handleClearSearch}
                className="text-muted-foreground hover:text-foreground absolute top-2.5 right-2.5"
              >
                <XIcon className="size-4" />
              </button>
            ) : null}
          </div>
          <Button type="submit" size="sm" variant="outline" className="h-9 rounded-lg">
            查询
          </Button>
        </form>

        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={statusIdx}
          onChange={handleStatusChange}
        />
      </div>

      <B2Table<UserSummary>
        columns={[
          {
            key: "userCode",
            header: "用户编码",
            cell: (u) => <span className="font-mono text-xs">{u.userCode}</span>,
          },
          {
            key: "username",
            header: "用户名",
            cell: (u) => (
              <div className="flex items-center gap-1.5">
                <span className="font-mono text-xs font-medium">{u.username}</span>
                {currentUser?.userCode === u.userCode ? (
                  <Badge className="bg-blue-50 text-blue-700 hover:bg-blue-50">当前账号</Badge>
                ) : null}
              </div>
            ),
          },
          {
            key: "displayName",
            header: "显示名称",
            cell: (u) => <span className="text-sm font-medium">{u.displayName}</span>,
          },
          {
            key: "roles",
            header: "分配角色",
            cell: (u) =>
              u.roleCodes.length === 0 ? (
                <span className="text-muted-foreground text-xs">未分配</span>
              ) : (
                <div className="flex flex-wrap gap-1">
                  {u.roleCodes.map((code) => (
                    <Badge key={code} variant="secondary" className="font-normal">
                      {roleNameMap.get(code) ?? code}
                    </Badge>
                  ))}
                </div>
              ),
          },
          {
            key: "status",
            header: "状态",
            cell: (u) => (
              <div className="flex flex-wrap items-center gap-1.5">
                <B2Badge status={u.status} labels={UserStatusLabels} />
                {u.loginLocked ? (
                  <span className="inline-flex items-center rounded-full bg-amber-50 px-2 py-0.5 text-xs font-semibold text-amber-700">
                    登录锁定
                  </span>
                ) : null}
              </div>
            ),
          },
          {
            key: "lastLoginAt",
            header: "最近登录",
            cell: (u) => (
              <span className="text-muted-foreground whitespace-nowrap font-mono text-xs">
                {formatDateTime(u.lastLoginAt)}
              </span>
            ),
          },
          auditTimeColumn<UserSummary>(),
          {
            key: "actions",
            header: "操作",
            cell: (u) => {
              const isSelf = currentUser?.userCode === u.userCode
              const statusBusy = pendingActionKey === `status:${u.userCode}`
              const unlockBusy = pendingActionKey === `unlock:${u.userCode}`

              return (
                <div className="flex flex-wrap items-center gap-1.5">
                  <PermissionGate permission="iam:user:write">
                    <Button
                      size="sm"
                      variant="outline"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={() => setEditUser(u)}
                    >
                      编辑
                    </Button>
                    <Button
                      size="sm"
                      variant="outline"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={() => setRolesUser(u)}
                    >
                      分配角色
                    </Button>
                    <Button
                      size="sm"
                      variant="outline"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={() => setResetPwdUser(u)}
                    >
                      重置密码
                    </Button>
                    {u.status === "ACTIVE" ? (
                      <ConfirmActionButton
                        label="禁用"
                        pending={statusBusy}
                        disabled={isSelf}
                        confirmTitle={`确认禁用用户「${u.username}」？`}
                        confirmDescription="禁用后该账号无法登录，且当前所有在线会话会立即失效。"
                        onConfirm={() => handleToggleStatus(u, "DISABLED")}
                        className="h-7 px-2 text-xs"
                      />
                    ) : (
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={statusBusy}
                        className="h-7 rounded-md px-2 text-xs text-emerald-700 hover:bg-emerald-50"
                        onClick={() => handleToggleStatus(u, "ACTIVE")}
                      >
                        {statusBusy ? "启用中…" : "启用"}
                      </Button>
                    )}
                    {u.loginLocked ? (
                      <Button
                        size="sm"
                        variant="outline"
                        disabled={unlockBusy}
                        className="h-7 rounded-md px-2 text-xs text-amber-700 hover:bg-amber-50"
                        onClick={() => handleUnlockLogin(u)}
                      >
                        {unlockBusy ? "解锁中…" : "解除锁定"}
                      </Button>
                    ) : null}
                  </PermissionGate>
                  <PermissionGate permission="iam:session:kick">
                    <Button
                      size="sm"
                      variant="outline"
                      className="h-7 rounded-md px-2 text-xs"
                      onClick={() => setSessionsUser(u)}
                    >
                      在线会话
                    </Button>
                  </PermissionGate>
                </div>
              )
            },
          },
        ]}
        data={content ?? []}
        loading={isLoading}
        error={error as Error | null}
        pagination={pagination}
        rowKey={(u) => u.userCode}
        emptyText="暂无符合条件的用户"
      />

      <CreateUserDialog open={createOpen} onOpenChange={setCreateOpen} />
      <EditUserDialog
        user={editUser}
        open={editUser !== null}
        onOpenChange={(o) => !o && setEditUser(null)}
      />
      <AssignRolesDialog
        user={rolesUser}
        open={rolesUser !== null}
        onOpenChange={(o) => !o && setRolesUser(null)}
      />
      <ResetPasswordDialog
        user={resetPwdUser}
        open={resetPwdUser !== null}
        onOpenChange={(o) => !o && setResetPwdUser(null)}
      />
      <UserSessionsDialog
        user={sessionsUser}
        isSelf={Boolean(sessionsUser && currentUser?.userCode === sessionsUser.userCode)}
        open={sessionsUser !== null}
        onOpenChange={(o) => !o && setSessionsUser(null)}
      />
    </div>
  )
}
