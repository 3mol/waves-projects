import {
  type NavGroup,
  filterNavSections,
  navSections,
  withDemoNav,
} from "@/components/layout/nav-config"
import { ChangePasswordDialog } from "@/features/auth/change-password-dialog"
import { logout } from "@/lib/api/auth"
import { getDemoStatus } from "@/lib/api/demo"
import { clearAuthUser, useAuth } from "@/lib/auth/auth-store"
import { cn } from "@/lib/utils"
import { useQueryClient } from "@tanstack/react-query"
import { Link, useNavigate, useRouterState } from "@tanstack/react-router"
import {
  ChevronRight,
  KeyRound,
  LogOut,
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  X,
} from "lucide-react"
import { useEffect, useMemo, useRef, useState } from "react"

const allNavGroups: NavGroup[] = navSections.flatMap((section) => section.groups)

export function WavesLogo({ size = 32 }: { size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 36 36"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
      className="shrink-0"
    >
      <defs>
        <linearGradient
          id="wavesLogoGradA"
          x1="0"
          y1="0"
          x2="36"
          y2="36"
          gradientUnits="userSpaceOnUse"
        >
          <stop offset="0%" stopColor="#1D49B8" />
          <stop offset="55%" stopColor="#2456D6" />
          <stop offset="100%" stopColor="#0EA5E9" />
        </linearGradient>
      </defs>
      <rect width="36" height="36" rx="9" fill="url(#wavesLogoGradA)" />
      <path
        d="M6.5 13.5C9.5 10.5 13 10.5 16 13.5C19 16.5 22.5 16.5 25.5 13.5C27 12 28.3 11.3 29.5 11.2"
        stroke="white"
        strokeWidth="2.5"
        strokeLinecap="round"
        strokeOpacity="0.55"
      />
      <path
        d="M6.5 19C9.5 16 13 16 16 19C19 22 22.5 22 25.5 19C27.2 17.3 28.3 16.7 29.5 16.6"
        stroke="white"
        strokeWidth="2.75"
        strokeLinecap="round"
        strokeOpacity="0.82"
      />
      <path
        d="M6.5 24.5C9.5 21.5 13 21.5 16 24.5C19 27.5 22.5 27.5 25.5 24.5C27.2 22.8 28.3 22.2 29.5 22.1"
        stroke="white"
        strokeWidth="3"
        strokeLinecap="round"
      />
    </svg>
  )
}

export function Sidebar() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { user } = useAuth()
  const [open, setOpen] = useState<Record<string, boolean>>(() => initialOpenState(pathname))
  const [collapsed, setCollapsed] = useState(false)
  const [query, setQuery] = useState("")
  const [passwordDialogOpen, setPasswordDialogOpen] = useState(false)
  const [demoEnabled, setDemoEnabled] = useState(false)
  const searchInputRef = useRef<HTMLInputElement>(null)

  useEffect(() => {
    let active = true
    getDemoStatus(true)
      .then(() => {
        if (active) setDemoEnabled(true)
      })
      .catch(() => {
        if (active) setDemoEnabled(false)
      })
    return () => {
      active = false
    }
  }, [])

  async function handleLogout() {
    try {
      await logout()
    } catch {
      // 忽略网络错误，确保本地态退出
    } finally {
      clearAuthUser()
      queryClient.clear()
      await navigate({ to: "/login", replace: true })
    }
  }

  useEffect(() => {
    setOpen((prev) => {
      const next = { ...prev }
      for (const g of allNavGroups) {
        if (isGroupMatch(pathname, g.prefix)) {
          next[g.prefix] = true
        }
      }
      return next
    })
  }, [pathname])

  useEffect(() => {
    function handleKeyDown(e: KeyboardEvent) {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault()
        setCollapsed(false)
        requestAnimationFrame(() => {
          searchInputRef.current?.focus()
        })
      }
    }
    window.addEventListener("keydown", handleKeyDown)
    return () => window.removeEventListener("keydown", handleKeyDown)
  }, [])

  const trimmedQuery = query.trim().toLowerCase()

  const effectiveSections = useMemo(() => withDemoNav(navSections, demoEnabled), [demoEnabled])
  const permittedSections = useMemo(
    () => filterNavSections(effectiveSections, user, ""),
    [effectiveSections, user],
  )
  const visibleNavGroups = useMemo(
    () => permittedSections.flatMap((s) => s.groups),
    [permittedSections],
  )
  const filteredSections = useMemo(
    () => filterNavSections(effectiveSections, user, query),
    [effectiveSections, user, query],
  )

  if (collapsed) {
    return (
      <aside className="border-b2-line bg-card text-b2-ink flex h-screen w-16 shrink-0 flex-col items-center border-r py-3 select-none">
        <button
          type="button"
          onClick={() => setCollapsed(false)}
          title="展开侧边栏"
          className="mb-3 rounded-xl p-1.5 transition hover:opacity-85"
        >
          <WavesLogo size={32} />
        </button>
        <div className="border-b2-line mb-2 w-8 border-b" />
        <nav className="flex-1 w-full space-y-1.5 overflow-y-auto px-2">
          {visibleNavGroups.map((group) => {
            const groupActive = isGroupMatch(pathname, group.prefix)
            const Icon = group.icon
            const targetTo = group.children[0]?.to ?? group.prefix
            return (
              <button
                key={group.prefix}
                type="button"
                title={group.label}
                onClick={() => {
                  setOpen((prev) => ({ ...prev, [group.prefix]: true }))
                  navigate({ to: targetTo })
                }}
                className={cn(
                  "flex h-11 w-full flex-col items-center justify-center gap-0.5 rounded-xl transition-colors",
                  groupActive
                    ? "bg-b2-accent text-white shadow-xs"
                    : "text-b2-muted hover:bg-b2-paper hover:text-b2-ink",
                )}
              >
                <Icon className="size-4" />
                <span className="text-xs leading-none font-medium">{group.label}</span>
              </button>
            )
          })}
        </nav>
        <div className="border-b2-line w-full space-y-1 border-t px-2 pt-2 flex flex-col items-center">
          <button
            type="button"
            onClick={handleLogout}
            title="退出登录"
            className="text-b2-muted hover:bg-b2-paper hover:text-destructive flex h-9 w-10 items-center justify-center rounded-lg transition-colors"
          >
            <LogOut className="size-4" />
          </button>
          <button
            type="button"
            onClick={() => setCollapsed(false)}
            title="展开侧边栏"
            className="text-b2-muted hover:bg-b2-paper hover:text-b2-ink flex h-9 w-10 items-center justify-center rounded-lg transition-colors"
          >
            <PanelLeftOpen className="size-4" />
          </button>
        </div>
        <ChangePasswordDialog open={passwordDialogOpen} onOpenChange={setPasswordDialogOpen} />
      </aside>
    )
  }

  return (
    <aside className="border-b2-line bg-card text-b2-ink flex h-screen w-60 shrink-0 flex-col border-r select-none">
      {/* 品牌头部 */}
      <div className="border-b2-line flex h-15 shrink-0 items-center justify-between gap-2 border-b px-4">
        <Link to="/goods" className="flex min-w-0 items-center gap-2.5">
          <WavesLogo size={32} />
          <div className="min-w-0">
            <div className="flex items-center gap-1.5">
              <span className="truncate text-base font-bold tracking-tight">Waves</span>
              <span className="bg-b2-accent-soft text-b2-accent rounded px-1.5 py-0.5 text-xs font-semibold">
                ERP
              </span>
            </div>
            <div className="text-b2-muted truncate text-xs">电商与供应链运营后台</div>
          </div>
        </Link>
        <button
          type="button"
          onClick={() => setCollapsed(true)}
          title="折叠为窄栏"
          className="text-b2-muted hover:bg-b2-paper hover:text-b2-ink shrink-0 rounded-lg p-1.5 transition-colors"
        >
          <PanelLeftClose className="size-4" />
        </button>
      </div>

      {/* 顶部菜单快速筛选 (⌘K) */}
      <div className="shrink-0 px-3 pt-3 pb-1.5">
        <div className="relative flex items-center">
          <Search className="text-b2-muted pointer-events-none absolute left-2.5 size-3.5" />
          <input
            ref={searchInputRef}
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Escape") {
                setQuery("")
                searchInputRef.current?.blur()
              }
            }}
            placeholder="搜索菜单..."
            className="border-b2-line bg-b2-paper text-b2-ink placeholder:text-b2-muted focus:border-b2-accent w-full rounded-lg border py-1.5 pr-11 pl-8 text-xs focus:outline-none"
          />
          {query ? (
            <button
              type="button"
              onClick={() => setQuery("")}
              title="清空搜索"
              className="text-b2-muted hover:text-b2-ink absolute right-2 rounded p-0.5"
            >
              <X className="size-3.5" />
            </button>
          ) : (
            <kbd className="border-b2-line text-b2-muted pointer-events-none absolute right-2 rounded border px-1.5 py-0.5 font-mono text-xs">
              ⌘K
            </kbd>
          )}
        </div>
      </div>

      {/* 业务域分组导航 */}
      <nav className="flex-1 space-y-4 overflow-y-auto px-3 py-2">
        {filteredSections.length === 0 ? (
          <div className="text-b2-muted px-3 py-6 text-center text-xs">
            {trimmedQuery ? `未找到匹配「${query}」的菜单项` : "当前账号暂无可访问菜单"}
          </div>
        ) : (
          filteredSections.map((section) => (
            <div key={section.title} className="space-y-1">
              <div className="text-b2-muted px-2.5 text-xs font-semibold tracking-wider">
                {section.title}
              </div>
              {section.groups.map((group) => {
                const isOpen = trimmedQuery ? true : (open[group.prefix] ?? false)
                const groupActive = isGroupMatch(pathname, group.prefix)
                const Icon = group.icon
                return (
                  <div key={group.prefix} className="space-y-0.5">
                    <button
                      type="button"
                      onClick={() => setOpen((p) => ({ ...p, [group.prefix]: !isOpen }))}
                      className={cn(
                        "flex w-full items-center gap-2.5 rounded-lg px-2.5 py-1.5 text-sm transition-colors",
                        groupActive
                          ? "text-b2-accent font-semibold"
                          : "text-b2-ink hover:bg-b2-paper",
                      )}
                    >
                      <span
                        className={cn(
                          "flex size-6 items-center justify-center rounded-md transition-colors",
                          groupActive ? "bg-b2-accent-soft text-b2-accent" : "text-b2-muted",
                        )}
                      >
                        <Icon className="size-4" />
                      </span>
                      <span className="flex-1 text-left">{group.label}</span>
                      <ChevronRight
                        className={cn(
                          "text-b2-muted size-3.5 transition-transform",
                          isOpen && "rotate-90",
                        )}
                      />
                    </button>
                    {isOpen && (
                      <div className="border-b2-line ml-5 space-y-0.5 border-l py-0.5 pl-3">
                        {group.children.map((child) => {
                          const active =
                            pathname === child.to ||
                            (child.to !== group.prefix && pathname.startsWith(`${child.to}/`))
                          return (
                            <Link
                              key={child.to}
                              to={child.to}
                              className={cn(
                                "flex items-center gap-2 rounded-lg px-2.5 py-1.5 text-xs transition-colors",
                                active
                                  ? "bg-b2-accent-soft text-b2-accent font-semibold"
                                  : "text-b2-muted hover:bg-b2-paper hover:text-b2-ink",
                              )}
                            >
                              <span
                                className={cn(
                                  "size-1.5 shrink-0 rounded-full",
                                  active ? "bg-b2-accent" : "bg-transparent",
                                )}
                              />
                              <span className="truncate">{child.label}</span>
                            </Link>
                          )
                        })}
                      </div>
                    )}
                  </div>
                )
              })}
            </div>
          ))
        )}
      </nav>

      {/* 底部当前用户与账号操作 */}
      <div className="border-b2-line shrink-0 border-t px-3 py-2.5">
        <div className="flex items-center justify-between gap-2">
          <div className="min-w-0">
            <div className="flex items-center gap-1.5">
              <span className="text-b2-ink truncate text-xs font-semibold">
                {user?.displayName ?? user?.username ?? "未登录"}
              </span>
              {user?.roles[0] ? (
                <span className="bg-b2-accent-soft text-b2-accent shrink-0 rounded px-1.5 py-0.5 text-[10px] font-semibold">
                  {user.roles[0]}
                </span>
              ) : null}
            </div>
            {user?.username ? (
              <div className="text-b2-muted truncate text-[11px]">@{user.username}</div>
            ) : null}
          </div>
          <div className="flex shrink-0 items-center gap-1">
            <button
              type="button"
              onClick={() => setPasswordDialogOpen(true)}
              title="修改密码"
              className="text-b2-muted hover:bg-b2-paper hover:text-b2-ink rounded-lg p-1.5 transition-colors"
            >
              <KeyRound className="size-3.5" />
            </button>
            <button
              type="button"
              onClick={handleLogout}
              title="退出登录"
              className="text-b2-muted hover:bg-b2-paper hover:text-destructive rounded-lg p-1.5 transition-colors"
            >
              <LogOut className="size-3.5" />
            </button>
          </div>
        </div>
      </div>
      <ChangePasswordDialog open={passwordDialogOpen} onOpenChange={setPasswordDialogOpen} />
    </aside>
  )
}

function isGroupMatch(pathname: string, prefix: string): boolean {
  return pathname === prefix || pathname.startsWith(`${prefix}/`)
}

function initialOpenState(pathname: string): Record<string, boolean> {
  const state: Record<string, boolean> = {}
  for (const g of allNavGroups) {
    if (isGroupMatch(pathname, g.prefix)) {
      state[g.prefix] = true
    }
  }
  return state
}
