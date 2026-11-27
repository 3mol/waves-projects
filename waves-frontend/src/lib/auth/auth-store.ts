import { fetchMe } from "@/lib/api/auth"
import type { AuthUser } from "@/lib/schemas/auth"
import { useSyncExternalStore } from "react"

export interface AuthState {
  initialized: boolean
  user: AuthUser | null
}

let state: AuthState = {
  initialized: false,
  user: null,
}

let inflightInit: Promise<AuthUser | null> | null = null
const listeners = new Set<() => void>()

function emit() {
  for (const listener of listeners) {
    listener()
  }
}

export function getAuthState(): AuthState {
  return state
}

export function subscribeAuth(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function setAuthUser(user: AuthUser) {
  state = { initialized: true, user }
  emit()
}

export function clearAuthUser() {
  state = { initialized: true, user: null }
  inflightInit = null
  emit()
}

/**
 * 首次加载或刷新页面时通过 HttpOnly Cookie 恢复会话（单飞去重）。
 */
export async function initAuth(): Promise<AuthUser | null> {
  if (state.initialized) {
    return state.user
  }
  if (!inflightInit) {
    inflightInit = fetchMe(true)
      .then((user) => {
        state = { initialized: true, user }
        emit()
        return user
      })
      .catch(() => {
        state = { initialized: true, user: null }
        emit()
        return null
      })
      .finally(() => {
        inflightInit = null
      })
  }
  return inflightInit
}

export function hasPermission(permission: string, user: AuthUser | null = state.user): boolean {
  if (!user) return false
  if (user.roles.includes("ADMIN") || user.permissions.includes("*")) return true
  return user.permissions.includes(permission)
}

export function hasRole(role: string, user: AuthUser | null = state.user): boolean {
  if (!user) return false
  return user.roles.includes(role)
}

export function useAuth(): AuthState {
  return useSyncExternalStore(subscribeAuth, getAuthState, getAuthState)
}

export function resetAuthForTest() {
  state = { initialized: false, user: null }
  inflightInit = null
  listeners.clear()
}
