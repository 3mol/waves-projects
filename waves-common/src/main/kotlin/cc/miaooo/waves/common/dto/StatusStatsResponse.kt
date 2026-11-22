package cc.miaooo.waves.common.dto

/**
 * 各单据域列表页 KPI 统计统一契约（`/stats` 端点返回体）。
 *
 * @property total 单据总数
 * @property byStatus 按状态枚举名聚合的数量
 * @property extra 域内补充指标（如手工建单数、待组履约数等）
 */
data class StatusStatsResponse(
    val total: Long,
    val byStatus: Map<String, Long>,
    val extra: Map<String, Long> = emptyMap(),
)
