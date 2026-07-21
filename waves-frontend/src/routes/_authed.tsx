import { Sidebar } from "@/components/layout/sidebar"
import { Outlet, createFileRoute } from "@tanstack/react-router"

export const Route = createFileRoute("/_authed")({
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
    </div>
  ),
})
