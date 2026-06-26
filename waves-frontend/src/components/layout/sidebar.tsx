import { Link, useRouterState } from "@tanstack/react-router"
import {
  Boxes,
  Package,
  ShoppingCart,
  Truck,
  Wallet,
  Warehouse,
  ArrowLeftRight,
} from "lucide-react"
import { cn } from "@/lib/utils"

interface NavItem {
  label: string
  to: string
  icon: React.ComponentType<{ className?: string }>
}

const navItems: NavItem[] = [
  { label: "商品", to: "/goods", icon: Package },
  { label: "库存", to: "/inventory", icon: Warehouse },
  { label: "采购", to: "/purchase", icon: ShoppingCart },
  { label: "订单", to: "/orders", icon: Boxes },
  { label: "物流", to: "/logistics", icon: Truck },
  { label: "结算", to: "/settlements", icon: Wallet },
  { label: "调拨", to: "/transfers", icon: ArrowLeftRight },
]

export function Sidebar() {
  const pathname = useRouterState({ select: s => s.location.pathname })

  return (
    <aside className="bg-sidebar text-sidebar-foreground flex h-screen w-56 flex-col border-r">
      <div className="flex h-14 items-center gap-2 border-b px-5">
        <span className="text-lg font-semibold">Waves</span>
        <span className="text-muted-foreground text-xs">后台管理</span>
      </div>
      <nav className="flex-1 overflow-y-auto py-3">
        {navItems.map(item => {
          const active = pathname === item.to || pathname.startsWith(`${item.to}/`)
          const Icon = item.icon
          return (
            <Link
              key={item.to}
              to={item.to}
              className={cn(
                "flex items-center gap-3 px-5 py-2 text-sm transition-colors",
                active
                  ? "bg-sidebar-accent text-sidebar-accent-foreground font-medium"
                  : "hover:bg-sidebar-accent/50",
              )}
            >
              <Icon className="size-4" />
              {item.label}
            </Link>
          )
        })}
      </nav>
    </aside>
  )
}
