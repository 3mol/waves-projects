import { Button } from "@/components/ui/button"
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { useAuth } from "@/lib/auth/auth-store"
import { Link, createFileRoute } from "@tanstack/react-router"
import { ShieldAlert } from "lucide-react"

export const Route = createFileRoute("/403")({
  component: ForbiddenPage,
})

function ForbiddenPage() {
  const { user } = useAuth()

  return (
    <div className="bg-b2-paper flex min-h-screen items-center justify-center p-4">
      <Card className="border-b2-line w-full max-w-md shadow-md">
        <CardHeader className="items-center space-y-3 text-center">
          <div className="bg-destructive/10 text-destructive flex size-14 items-center justify-center rounded-2xl">
            <ShieldAlert className="size-7" />
          </div>
          <div>
            <CardTitle className="text-b2-ink text-xl">403 · 暂无访问权限</CardTitle>
            <CardDescription className="mt-1.5">
              当前账号暂无访问该页面或执行该操作的权限，请联系系统管理员分配对应角色。
            </CardDescription>
          </div>
        </CardHeader>
        <CardContent className="space-y-4">
          {user ? (
            <div className="bg-b2-paper border-b2-line rounded-lg border px-3.5 py-2.5 text-xs">
              <div className="text-b2-ink font-medium">
                当前账号：{user.displayName}（@{user.username}）
              </div>
              <div className="text-b2-muted mt-1">
                已分配角色：{user.roles.length > 0 ? user.roles.join("、") : "无"}
              </div>
            </div>
          ) : null}
          <div className="flex gap-2">
            <Button asChild className="flex-1">
              <Link to="/goods">返回工作台</Link>
            </Button>
            <Button asChild variant="outline" className="flex-1">
              <Link to="/login">切换账号</Link>
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  )
}
