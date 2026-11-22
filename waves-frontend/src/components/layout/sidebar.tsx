import { cn } from "@/lib/utils"
import { Link, useRouterState } from "@tanstack/react-router"
import {
  ArrowLeftRight,
  Boxes,
  ChevronRight,
  ListTodo,
  type LucideIcon,
  Package,
  ShoppingCart,
  Truck,
  Wallet,
  Warehouse,
} from "lucide-react"
import { useEffect, useState } from "react"

interface NavChild {
  label: string
  to: string
}

interface NavGroup {
  label: string
  icon: LucideIcon
  prefix: string
  children: NavChild[]
}

const navGroups: NavGroup[] = [
  {
    label: "商品",
    icon: Package,
    prefix: "/goods",
    children: [
      { label: "商品管理", to: "/goods" },
      { label: "SPU", to: "/goods/spus" },
      { label: "SKU", to: "/goods/skus" },
      { label: "类目", to: "/goods/categories" },
      { label: "属性定义", to: "/goods/attribute-defs" },
      { label: "属性组", to: "/goods/attribute-groups" },
    ],
  },
  {
    label: "库存",
    icon: Warehouse,
    prefix: "/inventory",
    children: [
      { label: "库存查询", to: "/inventory" },
      { label: "仓库管理", to: "/inventory/warehouses" },
      { label: "入库单", to: "/inventory/inbound-orders" },
      { label: "出库单", to: "/inventory/outbound-orders" },
      { label: "库存日志", to: "/inventory/transactions" },
    ],
  },
  {
    label: "采购",
    icon: ShoppingCart,
    prefix: "/purchase",
    children: [
      { label: "采购单", to: "/purchase/purchase-orders" },
      { label: "收货单", to: "/purchase/receive-orders" },
      { label: "采购退货", to: "/purchase/returns" },
      { label: "供应商", to: "/purchase/suppliers" },
    ],
  },
  {
    label: "订单",
    icon: Boxes,
    prefix: "/orders",
    children: [
      { label: "销售订单", to: "/orders/sales-orders" },
      { label: "履约订单", to: "/orders/fulfillment-orders" },
      { label: "包裹", to: "/orders/packages" },
      { label: "平台同步", to: "/orders/sync" },
    ],
  },
  {
    label: "结算",
    icon: Wallet,
    prefix: "/settlements",
    children: [
      { label: "结算单", to: "/settlements/settlement-orders" },
      { label: "结算明细", to: "/settlements/items" },
      { label: "付款记录", to: "/settlements/payments" },
    ],
  },
  {
    label: "物流",
    icon: Truck,
    prefix: "/logistics",
    children: [
      { label: "运单", to: "/logistics/shipments" },
      { label: "多包裹货件", to: "/logistics/multi-package-shipments" },
      { label: "物流渠道", to: "/logistics/channels" },
      { label: "运费模板", to: "/logistics/freight-templates" },
    ],
  },
  {
    label: "调拨",
    icon: ArrowLeftRight,
    prefix: "/transfers",
    children: [
      { label: "调拨计划", to: "/transfers/transfer-plans" },
      { label: "调拨单", to: "/transfers/transfer-orders" },
      { label: "调拨履约", to: "/transfers/fulfillments" },
    ],
  },
  {
    label: "任务",
    icon: ListTodo,
    prefix: "/tasks",
    children: [{ label: "任务中心", to: "/tasks" }],
  },
]

export function Sidebar() {
  const pathname = useRouterState({ select: (s) => s.location.pathname })
  const [open, setOpen] = useState<Record<string, boolean>>(() => initialOpenState(pathname))

  useEffect(() => {
    setOpen((prev) => {
      const next = { ...prev }
      for (const g of navGroups) {
        if (pathname === g.prefix || pathname.startsWith(`${g.prefix}/`)) {
          next[g.prefix] = true
        }
      }
      return next
    })
  }, [pathname])

  return (
    <aside className="bg-sidebar text-sidebar-foreground flex h-screen w-56 flex-col border-r">
      <div className="flex h-14 items-center gap-2 border-b px-5">
        <span className="text-lg font-semibold">Waves</span>
        <span className="text-muted-foreground text-xs">后台管理</span>
      </div>
      <nav className="flex-1 overflow-y-auto py-2">
        {navGroups.map((group) => {
          const isOpen = open[group.prefix] ?? false
          const groupActive = pathname === group.prefix || pathname.startsWith(`${group.prefix}/`)
          const Icon = group.icon
          return (
            <div key={group.prefix} className="mb-0.5">
              <button
                type="button"
                onClick={() => setOpen((p) => ({ ...p, [group.prefix]: !isOpen }))}
                className={cn(
                  "flex w-full items-center gap-2 px-4 py-2 text-sm transition-colors",
                  groupActive
                    ? "text-sidebar-accent-foreground font-medium"
                    : "hover:bg-sidebar-accent/50",
                )}
              >
                <Icon className="size-4" />
                <span className="flex-1 text-left">{group.label}</span>
                <ChevronRight
                  className={cn(
                    "text-muted-foreground size-3.5 transition-transform",
                    isOpen && "rotate-90",
                  )}
                />
              </button>
              {isOpen && (
                <div className="mb-1">
                  {group.children.map((child) => {
                    const active = pathname === child.to
                    return (
                      <Link
                        key={child.to}
                        to={child.to}
                        className={cn(
                          "flex items-center pl-11 pr-4 py-1.5 text-sm transition-colors",
                          active
                            ? "bg-sidebar-accent text-sidebar-accent-foreground font-medium"
                            : "text-muted-foreground hover:bg-sidebar-accent/50 hover:text-foreground",
                        )}
                      >
                        {child.label}
                      </Link>
                    )
                  })}
                </div>
              )}
            </div>
          )
        })}
      </nav>
    </aside>
  )
}

function initialOpenState(pathname: string): Record<string, boolean> {
  const state: Record<string, boolean> = {}
  for (const g of navGroups) {
    if (pathname === g.prefix || pathname.startsWith(`${g.prefix}/`)) {
      state[g.prefix] = true
    }
  }
  return state
}
