import { hasPermission, useAuth } from "@/lib/auth/auth-store"
import type { AuthUser } from "@/lib/schemas/auth"
import type { ReactNode } from "react"

export type PermissionMatchMode = "any" | "all"

export function checkPermissions(
  permission: string | readonly string[],
  user: AuthUser | null,
  mode: PermissionMatchMode = "any",
): boolean {
  const list = Array.isArray(permission) ? permission : [permission]
  if (list.length === 0) return true
  if (mode === "all") {
    return list.every((code) => hasPermission(code, user))
  }
  return list.some((code) => hasPermission(code, user))
}

export function usePermission(
  permission: string | readonly string[],
  mode: PermissionMatchMode = "any",
): boolean {
  const { user } = useAuth()
  return checkPermissions(permission, user, mode)
}

export interface PermissionGateProps {
  permission: string | readonly string[]
  mode?: PermissionMatchMode
  fallback?: ReactNode
  children: ReactNode
}

export function PermissionGate({
  permission,
  mode = "any",
  fallback = null,
  children,
}: PermissionGateProps) {
  const allowed = usePermission(permission, mode)
  return allowed ? <>{children}</> : <>{fallback}</>
}
