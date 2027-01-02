import { hasPermission, hasRole } from "@/lib/auth/auth-store"
import type { AuthUser } from "@/lib/schemas/auth"
import {
  Activity,
  ArrowLeftRight,
  BookOpen,
  Boxes,
  LayoutDashboard,
  ListTodo,
  type LucideIcon,
  Package,
  ShieldCheck,
  ShoppingCart,
  Truck,
  Wallet,
  Warehouse,
} from "lucide-react"

export interface NavChild {
  label: string
  to: string
  permission?: string
  role?: string
}

export function canAccessNavChild(child: NavChild, user: AuthUser | null): boolean {
  if (!user) return false
  if (child.role) return hasRole(child.role, user)
  if (child.permission) return hasPermission(child.permission, user)
  return true
}

export interface NavGroup {
  label: string
  icon: LucideIcon
  prefix: string
  children: NavChild[]
}

export interface NavSection {
  title: string
  groups: NavGroup[]
}

export const navSections: NavSection[] = [
  {
    title: "概览",
    groups: [
      {
        label: "经营看板",
        icon: LayoutDashboard,
        prefix: "/dashboard",
        children: [{ label: "经营总览", to: "/dashboard", permission: "stats:dashboard:read" }],
      },
    ],
  },
  {
    title: "商品与订单",
    groups: [
      {
        label: "商品",
        icon: Package,
        prefix: "/goods",
        children: [
          { label: "商品管理", to: "/goods", permission: "goods:item:read" },
          { label: "商品刊登", to: "/goods/publish", permission: "goods:item:read" },
          { label: "货源采集", to: "/goods/sourcing", permission: "goods:sourcing:read" },
          { label: "SPU", to: "/goods/spus", permission: "goods:spu:read" },
          { label: "SKU", to: "/goods/skus", permission: "goods:sku:read" },
          { label: "类目", to: "/goods/categories", permission: "goods:category:read" },
          { label: "属性定义", to: "/goods/attribute-defs", permission: "goods:attr:read" },
          { label: "属性组", to: "/goods/attribute-groups", permission: "goods:attr:read" },
        ],
      },
      {
        label: "订单",
        icon: Boxes,
        prefix: "/orders",
        children: [
          { label: "销售订单", to: "/orders/sales-orders", permission: "order:sales:read" },
          {
            label: "履约订单",
            to: "/orders/fulfillment-orders",
            permission: "order:fulfillment:read",
          },
          { label: "包裹", to: "/orders/packages", permission: "order:package:read" },
          { label: "平台同步", to: "/orders/sync", permission: "order:sync:read" },
        ],
      },
    ],
  },
  {
    title: "仓储与供应链",
    groups: [
      {
        label: "库存",
        icon: Warehouse,
        prefix: "/inventory",
        children: [
          { label: "库存查询", to: "/inventory", permission: "inventory:stock:read" },
          {
            label: "仓库管理",
            to: "/inventory/warehouses",
            permission: "inventory:warehouse:read",
          },
          {
            label: "店铺库存规则",
            to: "/inventory/shop-rules",
            permission: "inventory:shop_rule:read",
          },
          {
            label: "渠道库存与可售监控",
            to: "/inventory/channel-stock",
            permission: "inventory:channel:read",
          },
          {
            label: "入库单",
            to: "/inventory/inbound-orders",
            permission: "inventory:inbound:read",
          },
          {
            label: "出库单",
            to: "/inventory/outbound-orders",
            permission: "inventory:outbound:read",
          },
          { label: "库存日志", to: "/inventory/transactions", permission: "inventory:stock:read" },
          {
            label: "存货成本台账",
            to: "/inventory/cost-ledger",
            permission: "inventory:cost:read",
          },
        ],
      },
      {
        label: "采购",
        icon: ShoppingCart,
        prefix: "/purchase",
        children: [
          {
            label: "采购草稿池",
            to: "/purchase/draft-pool",
            permission: "purchase:order:read",
          },
          { label: "采购单", to: "/purchase/purchase-orders", permission: "purchase:order:read" },
          { label: "收货单", to: "/purchase/receive-orders", permission: "purchase:receive:read" },
          { label: "采购退货", to: "/purchase/returns", permission: "purchase:return:read" },
          { label: "供应商", to: "/purchase/suppliers", permission: "purchase:supplier:read" },
        ],
      },
      {
        label: "调拨",
        icon: ArrowLeftRight,
        prefix: "/transfers",
        children: [
          { label: "调拨计划", to: "/transfers/transfer-plans", permission: "transfer:plan:read" },
          { label: "调拨单", to: "/transfers/transfer-orders", permission: "transfer:order:read" },
          {
            label: "调拨履约",
            to: "/transfers/fulfillments",
            permission: "transfer:fulfillment:read",
          },
        ],
      },
      {
        label: "物流",
        icon: Truck,
        prefix: "/logistics",
        children: [
          { label: "运单", to: "/logistics/shipments", permission: "logistics:shipment:read" },
          {
            label: "多包裹货件",
            to: "/logistics/multi-package-shipments",
            permission: "logistics:shipment:read",
          },
          { label: "物流渠道", to: "/logistics/channels", permission: "logistics:channel:read" },
          {
            label: "运费模板",
            to: "/logistics/freight-templates",
            permission: "logistics:freight:read",
          },
        ],
      },
    ],
  },
  {
    title: "财务结算",
    groups: [
      {
        label: "结算",
        icon: Wallet,
        prefix: "/settlements",
        children: [
          {
            label: "结算单",
            to: "/settlements/settlement-orders",
            permission: "settlement:order:read",
          },
          { label: "结算明细", to: "/settlements/items", permission: "settlement:item:read" },
          { label: "付款记录", to: "/settlements/payments", permission: "settlement:payment:read" },
          {
            label: "对账单管理",
            to: "/settlements/reconciliations",
            permission: "settlement:reconciliation:read",
          },
          {
            label: "账期与账龄",
            to: "/settlements/credit-terms",
            permission: "settlement:credit_term:read",
          },
        ],
      },
    ],
  },
  {
    title: "系统工具",
    groups: [
      {
        label: "任务",
        icon: ListTodo,
        prefix: "/tasks",
        children: [{ label: "任务中心", to: "/tasks", permission: "task:job:read" }],
      },
      {
        label: "基础数据",
        icon: BookOpen,
        prefix: "/base",
        children: [
          { label: "数据字典", to: "/base/dicts", permission: "base:dict:read" },
          { label: "店铺管理", to: "/base/shops", permission: "base:shop:read" },
          {
            label: "汇率管理",
            to: "/base/exchange-rates",
            permission: "base:exchange_rate:read",
          },
          {
            label: "素材中心",
            to: "/base/assets",
            permission: "base:asset:read",
          },
        ],
      },
      {
        label: "权限与账号",
        icon: ShieldCheck,
        prefix: "/system",
        children: [
          { label: "用户管理", to: "/system/users", permission: "iam:user:read" },
          { label: "角色权限", to: "/system/roles", permission: "iam:role:read" },
        ],
      },
      {
        label: "系统运维",
        icon: Activity,
        prefix: "/ops",
        children: [{ label: "事件与死信运维", to: "/ops/events", role: "ADMIN" }],
      },
    ],
  },
]

export const demoNavChild: NavChild = {
  label: "演示控制台",
  to: "/demo",
  permission: "demo:view",
}

export function withDemoNav(sections: NavSection[], enabled: boolean): NavSection[] {
  if (!enabled) return sections
  return sections.map((section) => ({
    ...section,
    groups: section.groups.map((group) =>
      group.prefix === "/ops" ? { ...group, children: [...group.children, demoNavChild] } : group,
    ),
  }))
}

export function findFirstPermittedRoute(
  user: AuthUser | null,
  sections: NavSection[] = navSections,
): string {
  for (const section of sections) {
    for (const group of section.groups) {
      for (const child of group.children) {
        if (canAccessNavChild(child, user)) {
          return child.to
        }
      }
    }
  }
  return "/403"
}

export function filterNavSections(
  sections: NavSection[],
  user: AuthUser | null,
  query = "",
): NavSection[] {
  const trimmed = query.trim().toLowerCase()
  return sections
    .map((section) => {
      const groups = section.groups
        .map((group) => {
          const permittedChildren = group.children.filter((child) => canAccessNavChild(child, user))
          if (permittedChildren.length === 0) return null
          if (!trimmed) {
            return { ...group, children: permittedChildren }
          }
          const groupMatched = group.label.toLowerCase().includes(trimmed)
          if (groupMatched) {
            return { ...group, children: permittedChildren }
          }
          const matchedChildren = permittedChildren.filter(
            (child) =>
              child.label.toLowerCase().includes(trimmed) ||
              child.to.toLowerCase().includes(trimmed),
          )
          return matchedChildren.length > 0 ? { ...group, children: matchedChildren } : null
        })
        .filter((g): g is NavGroup => g !== null)
      return groups.length > 0 ? { ...section, groups } : null
    })
    .filter((s): s is NavSection => s !== null)
}
