import { PermissionGate } from "@/components/auth/permission-gate"
import { Sidebar } from "@/components/layout/sidebar"
import { ImportProgressDock } from "@/features/tasks/import-progress-dock"
import { DEFAULT_UNAUTHORIZED_MESSAGE } from "@/lib/api/client"
import { getLastAuthError, initAuth, setPendingAuthNotice } from "@/lib/auth/auth-store"
import { paginationSearchSchema } from "@/lib/search"
import { Outlet, createFileRoute, redirect } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed")({
  // 列表页分页状态（?page=&size=）声明在布局路由上，所有子路由共享，
  // usePagedQuery 从 URL 读写；详情页等不带参数时 URL 保持干净。
  validateSearch: paginationSearchSchema,
  beforeLoad: async ({ location }) => {
    const user = await initAuth()
    if (!user) {
      setPendingAuthNotice(getLastAuthError() || DEFAULT_UNAUTHORIZED_MESSAGE)
      throw redirect({
        to: "/login",
        search: { redirect: location.href },
      })
    }
  },
  component: () => (
    <div className="flex h-screen">
      <Sidebar />
      {/* 顶栏已移除（与左侧导航信息重复）；页面标题由各页 B2PageHeader 承担 */}
      <main className="flex flex-1 flex-col overflow-hidden">
        <div className="flex-1 overflow-y-auto p-6">
          <Outlet />
        </div>
      </main>
      {/* 全局导入进度 Dock：有进行中的导入任务时右下角出现 */}
      <PermissionGate permission="task:job:read">
        <ImportProgressDock />
      </PermissionGate>
    </div>
  ),
})
