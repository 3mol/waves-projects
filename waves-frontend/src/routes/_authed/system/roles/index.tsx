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
import { CreateRoleDialog, EditRoleDialog } from "@/features/iam/role-dialogs"
import { RolePermissionsSheet } from "@/features/iam/role-permissions-sheet"
import { ApiError } from "@/lib/api/client"
import { deleteRole } from "@/lib/api/iam"
import { hasPermission, initAuth } from "@/lib/auth/auth-store"
import { useRoleList } from "@/lib/queries/use-iam"
import { type RoleDto, type RoleStatus, RoleStatusLabels } from "@/lib/schemas/iam"
import { useQueryClient } from "@tanstack/react-query"
import { createFileRoute, redirect } from "@tanstack/react-router"
import { PlusIcon, SearchIcon, XIcon } from "lucide-react"
import { useMemo, useState } from "react"
import { toast } from "sonner"

export const Route = createFileRoute("/_authed/system/roles/")({
  beforeLoad: async () => {
    const user = await initAuth()
    if (!hasPermission("iam:role:read", user)) {
      throw redirect({ to: "/403" })
    }
  },
  component: RolesPage,
})

const STATUS_FILTERS: { label: string; value?: RoleStatus }[] = [
  { label: "全部状态" },
  { label: "启用", value: "ACTIVE" },
  { label: "禁用", value: "DISABLED" },
]

function RolesPage() {
  const queryClient = useQueryClient()
  const canWrite = usePermission("iam:role:write")
  const rolesQuery = useRoleList()

  const [keyword, setKeyword] = useState("")
  const [statusIdx, setStatusIdx] = useState(0)
  const statusFilter = STATUS_FILTERS[statusIdx]?.value

  const [createOpen, setCreateOpen] = useState(false)
  const [editRole, setEditRole] = useState<RoleDto | null>(null)
  const [permRole, setPermRole] = useState<RoleDto | null>(null)
  const [deletingCode, setDeletingCode] = useState<string | null>(null)

  const filteredRoles = useMemo(() => {
    const q = keyword.trim().toLowerCase()
    return (rolesQuery.data ?? []).filter((role) => {
      if (statusFilter && role.status !== statusFilter) return false
      if (!q) return true
      return (
        role.roleCode.toLowerCase().includes(q) ||
        role.roleName.toLowerCase().includes(q) ||
        (role.description ?? "").toLowerCase().includes(q)
      )
    })
  }, [rolesQuery.data, keyword, statusFilter])

  async function handleDeleteRole(role: RoleDto) {
    setDeletingCode(role.roleCode)
    try {
      await deleteRole(role.roleCode)
      toast.success(`角色「${role.roleName}（${role.roleCode}）」已删除`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "roles"] })
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "删除角色失败")
    } finally {
      setDeletingCode(null)
    }
  }

  return (
    <div className="space-y-5">
      <B2PageHeader
        title="角色权限"
        actions={
          <PermissionGate permission="iam:role:write">
            <Button size="sm" className="rounded-lg" onClick={() => setCreateOpen(true)}>
              <PlusIcon className="mr-1 size-4" />
              新建角色
            </Button>
          </PermissionGate>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="relative w-72">
          <SearchIcon className="text-muted-foreground pointer-events-none absolute top-2.5 left-2.5 size-4" />
          <Input
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            placeholder="搜索角色编码、名称或说明…"
            className="h-9 pr-8 pl-8 text-xs"
          />
          {keyword ? (
            <button
              type="button"
              aria-label="清空搜索"
              onClick={() => setKeyword("")}
              className="text-muted-foreground hover:text-foreground absolute top-2.5 right-2.5"
            >
              <XIcon className="size-4" />
            </button>
          ) : null}
        </div>

        <FilterChips
          items={STATUS_FILTERS.map((f) => f.label)}
          active={statusIdx}
          onChange={setStatusIdx}
        />
      </div>

      <B2Table<RoleDto>
        columns={[
          {
            key: "roleCode",
            header: "角色编码",
            cell: (r) => (
              <div className="flex items-center gap-1.5">
                <span className="font-mono text-xs font-semibold">{r.roleCode}</span>
                {r.builtIn ? (
                  <Badge variant="secondary" className="px-1.5 py-0 text-[10px]">
                    内置
                  </Badge>
                ) : null}
              </div>
            ),
          },
          {
            key: "roleName",
            header: "角色名称",
            cell: (r) => <span className="text-sm font-medium">{r.roleName}</span>,
          },
          {
            key: "description",
            header: "说明",
            className: "max-w-72 truncate text-xs text-muted-foreground",
            cell: (r) => <span title={r.description ?? ""}>{r.description || "—"}</span>,
          },
          {
            key: "status",
            header: "状态",
            cell: (r) => <B2Badge status={r.status} labels={RoleStatusLabels} />,
          },
          {
            key: "permissions",
            header: "权限数量",
            cell: (r) =>
              r.roleCode === "ADMIN" ? (
                <Badge className="bg-blue-50 font-mono text-blue-700 hover:bg-blue-50">
                  全部权限 (*)
                </Badge>
              ) : (
                <span className="font-mono text-xs">{r.permissionCodes.length} 项</span>
              ),
          },
          auditTimeColumn<RoleDto>(),
          {
            key: "actions",
            header: "操作",
            cell: (r) => (
              <div className="flex flex-wrap items-center gap-1.5">
                <Button
                  size="sm"
                  variant="outline"
                  className="h-7 rounded-md px-2.5 text-xs"
                  onClick={() => setPermRole(r)}
                >
                  {r.roleCode === "ADMIN" || !canWrite ? "查看权限" : "配置权限"}
                </Button>
                <PermissionGate permission="iam:role:write">
                  <Button
                    size="sm"
                    variant="outline"
                    className="h-7 rounded-md px-2.5 text-xs"
                    onClick={() => setEditRole(r)}
                  >
                    编辑
                  </Button>
                  {!r.builtIn ? (
                    <ConfirmActionButton
                      label="删除"
                      pending={deletingCode === r.roleCode}
                      confirmTitle={`确认删除角色「${r.roleName}」？`}
                      confirmDescription={`角色编码 ${r.roleCode} 删除后不可恢复；若仍绑定有用户则会阻止删除。`}
                      onConfirm={() => handleDeleteRole(r)}
                      className="h-7 px-2.5 text-xs"
                    />
                  ) : null}
                </PermissionGate>
              </div>
            ),
          },
        ]}
        data={filteredRoles}
        loading={rolesQuery.isLoading}
        error={rolesQuery.error as Error | null}
        rowKey={(r) => r.roleCode}
        emptyText="暂无匹配的角色"
      />

      <CreateRoleDialog
        open={createOpen}
        onOpenChange={setCreateOpen}
        onCreatedAndConfigure={(role) => setPermRole(role)}
      />
      <EditRoleDialog
        role={editRole}
        open={editRole !== null}
        onOpenChange={(o) => !o && setEditRole(null)}
      />
      <RolePermissionsSheet
        role={permRole}
        open={permRole !== null}
        onOpenChange={(o) => !o && setPermRole(null)}
      />
    </div>
  )
}
