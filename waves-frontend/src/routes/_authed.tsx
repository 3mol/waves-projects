import { Sidebar } from "@/components/layout/sidebar"
import { ImportProgressDock } from "@/features/tasks/import-progress-dock"
import { paginationSearchSchema } from "@/lib/search"
import { Outlet, createFileRoute } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed")({
  // 列表页分页状态（?page=&size=）声明在布局路由上，所有子路由共享，
  // usePagedQuery 从 URL 读写；详情页等不带参数时 URL 保持干净。
  validateSearch: paginationSearchSchema,
  component: () => (
    <div className="flex h-screen">
      <Sidebar />
      <main className="flex flex-1 flex-col overflow-hidden">
        <header className="bg-background flex h-14 items-center border-b px-6">
          <h1 className="text-base font-semibold">Waves 运营后台</h1>
        </header>
        <div className="flex-1 overflow-y-auto p-6">
          <Outlet />
        </div>
      </main>
      {/* 全局导入进度 Dock：有进行中的导入任务时右下角出现 */}
      <ImportProgressDock />
    </div>
  ),
})
