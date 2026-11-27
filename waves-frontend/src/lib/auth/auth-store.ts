import { fetchMe } from "@/lib/api/auth"
import { ApiError, DEFAULT_UNAUTHORIZED_MESSAGE } from "@/lib/api/client"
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
let lastAuthErrorMessage: string | null = null
let pendingAuthNotice: string | null = null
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
  lastAuthErrorMessage = null
  pendingAuthNotice = null
  state = { initialized: true, user }
  emit()
}

export function clearAuthUser() {
  state = { initialized: true, user: null }
  inflightInit = null
  emit()
}

export function getLastAuthError(): string | null {
  return lastAuthErrorMessage
}

export function setPendingAuthNotice(message: string) {
  pendingAuthNotice = message
}

export function consumePendingAuthNotice(): string | null {
  const msg = pendingAuthNotice
  pendingAuthNotice = null
  return msg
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
        lastAuthErrorMessage = null
        state = { initialized: true, user }
        emit()
        return user
      })
      .catch((err) => {
        if (err instanceof ApiError && err.httpStatus === 401) {
          lastAuthErrorMessage = err.message || DEFAULT_UNAUTHORIZED_MESSAGE
        } else {
          lastAuthErrorMessage = null
        }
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
  lastAuthErrorMessage = null
  pendingAuthNotice = null
  listeners.clear()
}
