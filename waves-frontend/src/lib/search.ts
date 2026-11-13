import { z } from "zod"

/**
 * 分页 search params（page/size）进 URL 的契约。
 *
 * 声明在 _authed 布局路由的 validateSearch 上，七个业务域的所有列表路由共享：
 * 刷新 / 回退 / 分享链接都不丢页码。
 *
 * 字段为 optional（而非 zod default）：URL 不携带默认值时保持干净，
 * 默认值（page=0、size=20）由 usePagedQuery 兜底。
 */
export const paginationSearchSchema = z.object({
  page: z.number().int().min(0).optional(),
  size: z.number().int().min(1).max(200).optional(),
})

export type PaginationSearch = z.infer<typeof paginationSearchSchema>
