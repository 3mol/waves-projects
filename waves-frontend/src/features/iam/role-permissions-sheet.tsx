import { usePermission } from "@/components/auth/permission-gate"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Checkbox } from "@/components/ui/checkbox"
import { Input } from "@/components/ui/input"
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from "@/components/ui/sheet"
import {
  collectDomainCodes,
  collectGroupCodes,
  collectPermissionCodes,
  filterPermissionTree,
  getDomainLabel,
  getSelectionState,
  togglePermissionCodes,
} from "@/features/iam/permission-tree-utils"
import { fetchMe } from "@/lib/api/auth"
import { ApiError } from "@/lib/api/client"
import { updateRolePermissions } from "@/lib/api/iam"
import { setAuthUser, useAuth } from "@/lib/auth/auth-store"
import { usePermissionTree } from "@/lib/queries/use-iam"
import type { RoleDto } from "@/lib/schemas/iam"
import { useQueryClient } from "@tanstack/react-query"
import {
  ChevronDownIcon,
  ChevronRightIcon,
  Loader2Icon,
  SearchIcon,
  ShieldCheckIcon,
} from "lucide-react"
import { useEffect, useMemo, useState } from "react"
import { toast } from "sonner"

export function RolePermissionsSheet({
  role,
  open,
  onOpenChange,
}: {
  role: RoleDto | null
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const queryClient = useQueryClient()
  const { user: currentUser } = useAuth()
  const canWrite = usePermission("iam:role:write")
  const treeQuery = usePermissionTree(open)

  const [query, setQuery] = useState("")
  const [selected, setSelected] = useState<Set<string>>(() => new Set())
  const [collapsedDomains, setCollapsedDomains] = useState<Set<string>>(() => new Set())
  const [saving, setSaving] = useState(false)

  const isAdminRole = role?.roleCode === "ADMIN"
  const readOnly = isAdminRole || !canWrite

  useEffect(() => {
    if (open && role) {
      setSelected(new Set(role.permissionCodes))
      setQuery("")
      setCollapsedDomains(new Set())
    }
  }, [open, role])

  const allDomains = treeQuery.data ?? []
  const allCodes = useMemo(() => collectPermissionCodes(allDomains), [allDomains])
  const filteredDomains = useMemo(
    () => filterPermissionTree(allDomains, query),
    [allDomains, query],
  )
  const visibleCodes = useMemo(() => collectPermissionCodes(filteredDomains), [filteredDomains])

  const effectiveSelected = useMemo(
    () => (isAdminRole ? new Set(allCodes) : selected),
    [isAdminRole, allCodes, selected],
  )

  function toggleDomainExpand(domain: string) {
    setCollapsedDomains((prev) => {
      const next = new Set(prev)
      if (next.has(domain)) {
        next.delete(domain)
      } else {
        next.add(domain)
      }
      return next
    })
  }

  async function handleSave() {
    if (!role || readOnly) return
    setSaving(true)
    try {
      const orderedCodes = Array.from(selected).sort()
      await updateRolePermissions(role.roleCode, orderedCodes)
      toast.success(`角色「${role.roleName}」权限已更新，在线用户立即生效`)
      await queryClient.invalidateQueries({ queryKey: ["iam", "roles"] })
      if (currentUser?.roles.includes(role.roleCode)) {
        fetchMe(true)
          .then(setAuthUser)
          .catch(() => {})
      }
      onOpenChange(false)
    } catch (err) {
      toast.error(err instanceof ApiError ? err.message : "保存权限配置失败")
    } finally {
      setSaving(false)
    }
  }

  return (
    <Sheet open={open} onOpenChange={(next) => !saving && onOpenChange(next)}>
      <SheetContent side="right" className="w-full gap-0 p-0 sm:max-w-3xl">
        <SheetHeader className="px-6 py-4 pr-12">
          <SheetTitle className="flex items-center gap-2">
            <ShieldCheckIcon className="text-primary size-5" />
            <span>
              {readOnly ? "查看角色权限" : "配置角色权限"} · {role?.roleName ?? ""}
            </span>
            {role ? (
              <Badge variant="outline" className="font-mono text-xs">
                {role.roleCode}
              </Badge>
            ) : null}
          </SheetTitle>
          <SheetDescription>
            权限树由各微服务启动时通过 <span className="font-mono">BasePermission</span>{" "}
            自动上报聚合，保存后无需重启或重新登录即实时生效。
          </SheetDescription>
        </SheetHeader>

        {isAdminRole ? (
          <div className="mx-6 mt-4 rounded-lg border border-blue-200 bg-blue-50 px-4 py-2.5 text-xs text-blue-800">
            超级管理员（<span className="font-mono font-semibold">ADMIN</span>
            ）默认拥有系统全量权限（含未来新接入服务自动上报的权限），无需手工勾选；下方展示当前全部已上报权限供查阅。
          </div>
        ) : !canWrite ? (
          <div className="mx-6 mt-4 rounded-lg border bg-muted/50 px-4 py-2.5 text-xs text-muted-foreground">
            当前账号仅有查看权限（需要 <span className="font-mono">iam:role:write</span>{" "}
            才可修改角色权限）。
          </div>
        ) : null}

        {/* 工具栏：搜索 / 折叠 / 批量勾选 */}
        <div className="flex flex-wrap items-center justify-between gap-2 border-b px-6 py-3">
          <div className="relative min-w-52 flex-1">
            <SearchIcon className="text-muted-foreground pointer-events-none absolute top-2.5 left-2.5 size-3.5" />
            <Input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="搜索权限名称、编码或来源服务…"
              className="h-8 pl-8 text-xs"
            />
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            <Button
              type="button"
              size="sm"
              variant="ghost"
              className="h-8 px-2 text-xs"
              onClick={() => setCollapsedDomains(new Set())}
            >
              展开全部
            </Button>
            <Button
              type="button"
              size="sm"
              variant="ghost"
              className="h-8 px-2 text-xs"
              onClick={() => setCollapsedDomains(new Set(allDomains.map((d) => d.domain)))}
            >
              收起全部
            </Button>
            {!readOnly ? (
              <>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="h-8 px-2.5 text-xs"
                  disabled={visibleCodes.length === 0 || saving}
                  onClick={() =>
                    setSelected((prev) => togglePermissionCodes(prev, visibleCodes, true))
                  }
                >
                  全选可见
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="h-8 px-2.5 text-xs"
                  disabled={visibleCodes.length === 0 || saving}
                  onClick={() =>
                    setSelected((prev) => togglePermissionCodes(prev, visibleCodes, false))
                  }
                >
                  清空可见
                </Button>
              </>
            ) : null}
          </div>
        </div>

        {/* 权限树主体 */}
        <div className="flex-1 space-y-3 overflow-y-auto px-6 py-4">
          {treeQuery.isLoading ? (
            <div className="text-muted-foreground flex items-center gap-2 py-8 text-sm">
              <Loader2Icon className="size-4 animate-spin" /> 正在加载动态权限树…
            </div>
          ) : treeQuery.error ? (
            <div className="text-destructive rounded-lg border p-4 text-sm">
              加载权限树失败：{(treeQuery.error as Error).message}
            </div>
          ) : filteredDomains.length === 0 ? (
            <div className="text-muted-foreground rounded-lg border p-8 text-center text-sm">
              {query.trim() ? `未找到匹配「${query}」的权限项` : "暂无已上报权限数据"}
            </div>
          ) : (
            filteredDomains.map((domain) => {
              const domainCodes = collectDomainCodes(domain)
              const domainCheckedCount = domainCodes.filter((c) => effectiveSelected.has(c)).length
              const domainState = getSelectionState(domainCodes, effectiveSelected)
              const isExpanded = query.trim().length > 0 || !collapsedDomains.has(domain.domain)

              return (
                <div key={domain.domain} className="overflow-hidden rounded-xl border bg-card">
                  <div className="bg-muted/40 flex items-center justify-between gap-2 px-4 py-2.5">
                    <div className="flex items-center gap-2.5">
                      <Checkbox
                        checked={domainState}
                        disabled={readOnly || saving}
                        onCheckedChange={(v) =>
                          setSelected((prev) =>
                            togglePermissionCodes(prev, domainCodes, v === true),
                          )
                        }
                      />
                      <button
                        type="button"
                        onClick={() => toggleDomainExpand(domain.domain)}
                        className="flex items-center gap-1.5 text-left text-sm font-semibold"
                      >
                        {isExpanded ? (
                          <ChevronDownIcon className="text-muted-foreground size-4" />
                        ) : (
                          <ChevronRightIcon className="text-muted-foreground size-4" />
                        )}
                        <span>{getDomainLabel(domain.domain)}</span>
                        <span className="text-muted-foreground font-mono text-xs font-normal">
                          ({domain.domain})
                        </span>
                      </button>
                    </div>
                    <span className="text-muted-foreground font-mono text-xs">
                      {domainCheckedCount} / {domainCodes.length}
                    </span>
                  </div>

                  {isExpanded ? (
                    <div className="divide-y">
                      {domain.groups.map((group) => {
                        const groupCodes = collectGroupCodes(group)
                        const groupState = getSelectionState(groupCodes, effectiveSelected)
                        const groupCheckboxId = `perm-group-${domain.domain}-${group.group}`
                        return (
                          <div key={group.group} className="space-y-2.5 px-4 py-3">
                            <label
                              htmlFor={groupCheckboxId}
                              className="flex cursor-pointer items-center gap-2 text-xs font-semibold"
                            >
                              <Checkbox
                                id={groupCheckboxId}
                                checked={groupState}
                                disabled={readOnly || saving}
                                onCheckedChange={(v) =>
                                  setSelected((prev) =>
                                    togglePermissionCodes(prev, groupCodes, v === true),
                                  )
                                }
                              />
                              <span>{group.group}</span>
                              <span className="text-muted-foreground font-normal">
                                （{groupCodes.filter((c) => effectiveSelected.has(c)).length}/
                                {groupCodes.length}）
                              </span>
                            </label>

                            <div className="grid grid-cols-1 gap-2 pl-6 sm:grid-cols-2">
                              {group.permissions.map((perm) => {
                                const checked = effectiveSelected.has(perm.code)
                                const permCheckboxId = `perm-item-${perm.code}`
                                return (
                                  <label
                                    key={perm.code}
                                    htmlFor={permCheckboxId}
                                    className="hover:bg-muted/40 flex cursor-pointer items-start gap-2 rounded-lg border px-3 py-2 text-xs transition-colors"
                                  >
                                    <Checkbox
                                      id={permCheckboxId}
                                      checked={checked}
                                      disabled={readOnly || saving}
                                      onCheckedChange={(v) =>
                                        setSelected((prev) =>
                                          togglePermissionCodes(prev, [perm.code], v === true),
                                        )
                                      }
                                      className="mt-0.5"
                                    />
                                    <span className="min-w-0 flex-1 space-y-0.5">
                                      <span className="flex flex-wrap items-center gap-1.5 font-medium">
                                        <span>{perm.displayName}</span>
                                        {perm.status === "DEPRECATED" ? (
                                          <Badge
                                            variant="outline"
                                            className="px-1 py-0 text-[10px]"
                                          >
                                            已废弃
                                          </Badge>
                                        ) : null}
                                      </span>
                                      <span className="text-muted-foreground flex flex-wrap items-center gap-1.5 font-mono text-[11px]">
                                        <span className="truncate">{perm.code}</span>
                                        <span className="bg-muted rounded px-1 py-0 text-[10px]">
                                          {perm.sourceService}
                                        </span>
                                      </span>
                                    </span>
                                  </label>
                                )
                              })}
                            </div>
                          </div>
                        )
                      })}
                    </div>
                  ) : null}
                </div>
              )
            })
          )}
        </div>

        {/* 底部汇总与保存栏 */}
        <div className="bg-background flex items-center justify-between gap-4 border-t px-6 py-3.5">
          <div className="text-muted-foreground text-xs">
            {isAdminRole ? (
              <span>已启用全量通配授权（共 {allCodes.length} 项权限）</span>
            ) : (
              <span>
                已选{" "}
                <span className="text-foreground font-mono font-semibold">{selected.size}</span> /{" "}
                <span className="font-mono">{allCodes.length}</span> 项权限
              </span>
            )}
          </div>
          <div className="flex items-center gap-2">
            <Button
              type="button"
              variant="outline"
              disabled={saving}
              onClick={() => onOpenChange(false)}
            >
              {readOnly ? "关闭" : "取消"}
            </Button>
            {!readOnly ? (
              <Button
                type="button"
                disabled={saving || treeQuery.isLoading || Boolean(treeQuery.error)}
                onClick={handleSave}
              >
                {saving ? "保存中…" : "保存权限配置"}
              </Button>
            ) : null}
          </div>
        </div>
      </SheetContent>
    </Sheet>
  )
}
