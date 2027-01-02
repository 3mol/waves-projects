package cc.miaooo.waves.goods.sourcing.service

import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 定时轮询 RUNNING 状态的 1688 采集任务。
 * 常驻注册 Bean（禁止 `@ConditionalOnProperty`），通过 `sourcingProperties.pollEnabled` 在运行期动态开关。
 */
@Component
class SourcingPollWorker(
    private val sourcingProperties: SourcingProperties,
    private val sourcingJobService: SourcingJobService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${waves.sourcing.poll-interval-ms:3000}")
    fun pollTick() {
        if (!sourcingProperties.pollEnabled) return
        val count = sourcingJobService.pollRunningJobs()
        if (count > 0) {
            log.debug("已轮询处理 {} 个运行中采集任务", count)
        }
    }
}
