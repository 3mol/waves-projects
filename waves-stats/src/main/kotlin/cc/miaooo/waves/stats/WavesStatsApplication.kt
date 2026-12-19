package cc.miaooo.waves.stats

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

/**
 * waves-stats 统计中心服务入口（port 8089）。
 *
 * 消费上游跨服务领域事件，经 ACL 反腐翻译为标准化 `StatsFactEvent` 后落入 `stats_fact_journal`
 * 并维护 4 张预聚合读模型宽表，配合 `waves-redis` 版本化读缓存支撑 `/dashboard` 首页经营看板。
 */
@SpringBootApplication
class WavesStatsApplication

fun main(args: Array<String>) {
    runApplication<WavesStatsApplication>(*args)
}
