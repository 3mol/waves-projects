import type { PermissionDomain, PermissionGroup } from "@/lib/schemas/iam"

export const PERMISSION_DOMAIN_LABELS: Record<string, string> = {
  goods: "商品中心",
  inventory: "库存中心",
  purchase: "采购管理",
  order: "订单与履约",
  logistics: "物流管理",
  transfer: "调拨管理",
  settlement: "财务结算",
  task: "任务中心",
  iam: "系统权限",
}

export function getDomainLabel(domain: string): string {
  return PERMISSION_DOMAIN_LABELS[domain] ?? domain
}

export function collectDomainCodes(domain: PermissionDomain): string[] {
  return domain.groups.flatMap((g) => g.permissions.map((p) => p.code))
}

export function collectGroupCodes(group: PermissionGroup): string[] {
  return group.permissions.map((p) => p.code)
}

export function collectPermissionCodes(domains: readonly PermissionDomain[]): string[] {
  return domains.flatMap(collectDomainCodes)
}

export function filterPermissionTree(
  domains: readonly PermissionDomain[],
  query: string,
): PermissionDomain[] {
  const q = query.trim().toLowerCase()
  if (!q) return [...domains]

  const result: PermissionDomain[] = []
  for (const domain of domains) {
    const domainLabel = getDomainLabel(domain.domain).toLowerCase()
    const domainMatches = domain.domain.toLowerCase().includes(q) || domainLabel.includes(q)

    const matchedGroups: PermissionGroup[] = []
    for (const group of domain.groups) {
      const groupMatches = domainMatches || group.group.toLowerCase().includes(q)
      if (groupMatches) {
        matchedGroups.push(group)
        continue
      }
      const matchedPerms = group.permissions.filter(
        (perm) =>
          perm.displayName.toLowerCase().includes(q) ||
          perm.code.toLowerCase().includes(q) ||
          perm.sourceService.toLowerCase().includes(q),
      )
      if (matchedPerms.length > 0) {
        matchedGroups.push({ ...group, permissions: matchedPerms })
      }
    }

    if (matchedGroups.length > 0) {
      result.push({ ...domain, groups: matchedGroups })
    }
  }
  return result
}

export function getSelectionState(
  codes: readonly string[],
  selected: ReadonlySet<string>,
): boolean | "indeterminate" {
  if (codes.length === 0) return false
  let checkedCount = 0
  for (const code of codes) {
    if (selected.has(code)) {
      checkedCount += 1
    }
  }
  if (checkedCount === 0) return false
  if (checkedCount === codes.length) return true
  return "indeterminate"
}

export function togglePermissionCodes(
  current: ReadonlySet<string>,
  targetCodes: readonly string[],
  checked: boolean,
): Set<string> {
  const next = new Set(current)
  for (const code of targetCodes) {
    if (checked) {
      next.add(code)
    } else {
      next.delete(code)
    }
  }
  return next
}
