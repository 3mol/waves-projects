import { listPermissionsTree, listRoles, listUserSessions, listUsers } from "@/lib/api/iam"
import { usePagedQuery } from "@/lib/hooks/use-paged-query"
import type { UserStatus } from "@/lib/schemas/iam"
import { useQuery } from "@tanstack/react-query"

export function useUserList(keyword: string, status: UserStatus | undefined) {
  return usePagedQuery({
    queryKey: ["iam", "users", { keyword: keyword.trim(), status }],
    fetcher: (page, size) =>
      listUsers({
        keyword: keyword.trim() || undefined,
        status,
        page,
        size,
      }),
  })
}

export function useRoleList(enabled = true) {
  return useQuery({
    queryKey: ["iam", "roles"],
    queryFn: () => listRoles(),
    enabled,
  })
}

export function usePermissionTree(enabled = true) {
  return useQuery({
    queryKey: ["iam", "permissions"],
    queryFn: () => listPermissionsTree(),
    enabled,
  })
}

export function useUserSessions(userCode: string | undefined, enabled = true) {
  return useQuery({
    queryKey: ["iam", "sessions", userCode],
    queryFn: () => listUserSessions(userCode as string),
    enabled: enabled && Boolean(userCode),
  })
}
