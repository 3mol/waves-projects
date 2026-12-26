import { findFirstPermittedRoute } from "@/components/layout/nav-config"
import { WavesLogo } from "@/components/layout/sidebar"
import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { login } from "@/lib/api/auth"
import { ApiError } from "@/lib/api/client"
import { consumePendingAuthNotice, initAuth, setAuthUser } from "@/lib/auth/auth-store"
import { type AuthUser, LoginFormSchema } from "@/lib/schemas/auth"
import { createFileRoute, redirect, useNavigate } from "@tanstack/react-router"
import { Eye, EyeOff, Lock, User } from "lucide-react"
import { useEffect, useState } from "react"
import { toast } from "sonner"
import { z } from "zod"

const loginSearchSchema = z.object({
  redirect: z.string().optional().catch(undefined),
})

function sanitizeRedirect(raw: string | undefined, user: AuthUser): string {
  if (!raw || !raw.startsWith("/") || raw.startsWith("//") || raw.startsWith("/login")) {
    return findFirstPermittedRoute(user)
  }
  return raw
}

export const Route = createFileRoute("/login")({
  validateSearch: loginSearchSchema,
  beforeLoad: async ({ search, cause }) => {
    if (cause === "preload") return
    const user = await initAuth()
    if (user) {
      const target = sanitizeRedirect(search.redirect, user)
      if (!target.includes("?") && !target.includes("#")) {
        throw redirect({ to: target })
      }
      throw redirect({ href: target })
    }
  },
  component: LoginPage,
})

function LoginPage() {
  const navigate = useNavigate()
  const { redirect: rawRedirect } = Route.useSearch()
  const [username, setUsername] = useState("")
  const [password, setPassword] = useState("")
  const [showPassword, setShowPassword] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [errorMsg, setErrorMsg] = useState<string | null>(null)

  useEffect(() => {
    const notice = consumePendingAuthNotice()
    if (notice) {
      toast.error(notice, { id: "auth-unauthorized" })
    }
  }, [])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setErrorMsg(null)
    const parsed = LoginFormSchema.safeParse({ username, password })
    if (!parsed.success) {
      setErrorMsg(parsed.error.issues[0]?.message ?? "请检查输入")
      return
    }

    setSubmitting(true)
    try {
      const res = await login(parsed.data.username, parsed.data.password)
      setAuthUser(res.user)
      const target = sanitizeRedirect(rawRedirect, res.user)
      await navigate({ href: target, replace: true })
    } catch (err) {
      if (err instanceof ApiError) {
        setErrorMsg(err.message)
      } else {
        setErrorMsg("登录失败，请稍后重试")
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="bg-b2-paper flex min-h-screen items-center justify-center p-4">
      <Card className="border-b2-line w-full max-w-md shadow-md">
        <CardHeader className="items-center space-y-3 text-center">
          <div className="flex items-center gap-3">
            <WavesLogo size={40} />
            <div className="text-left">
              <div className="flex items-center gap-1.5">
                <span className="text-b2-ink text-xl font-bold tracking-tight">Waves</span>
                <span className="bg-b2-accent-soft text-b2-accent rounded px-1.5 py-0.5 text-xs font-semibold">
                  ERP
                </span>
              </div>
              <p className="text-b2-muted text-xs">电商与供应链运营后台</p>
            </div>
          </div>
          <div>
            <CardTitle className="text-b2-ink text-lg">账号登录</CardTitle>
            <CardDescription className="mt-1">使用您的系统账号与密码登录操作台</CardDescription>
          </div>
        </CardHeader>
        <CardContent>
          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-1.5">
              <Label htmlFor="login-username">用户名</Label>
              <div className="relative">
                <User className="text-b2-muted pointer-events-none absolute top-2.5 left-3 size-4" />
                <Input
                  id="login-username"
                  type="text"
                  autoComplete="username"
                  placeholder="请输入用户名"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  className="pl-9"
                  disabled={submitting}
                />
              </div>
            </div>

            <div className="space-y-1.5">
              <Label htmlFor="login-password">密码</Label>
              <div className="relative">
                <Lock className="text-b2-muted pointer-events-none absolute top-2.5 left-3 size-4" />
                <Input
                  id="login-password"
                  type={showPassword ? "text" : "password"}
                  autoComplete="current-password"
                  placeholder="请输入密码"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="pr-9 pl-9"
                  disabled={submitting}
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((prev) => !prev)}
                  className="text-b2-muted hover:text-b2-ink absolute top-2 right-2.5 rounded p-0.5"
                  aria-label={showPassword ? "隐藏密码" : "显示密码"}
                >
                  {showPassword ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
                </button>
              </div>
            </div>

            {errorMsg ? (
              <div className="bg-destructive/10 text-destructive rounded-md px-3 py-2 text-xs font-medium">
                {errorMsg}
              </div>
            ) : null}

            <Button type="submit" className="w-full" disabled={submitting}>
              {submitting ? "登录中..." : "登 录"}
            </Button>
          </form>
        </CardContent>
      </Card>
    </div>
  )
}
