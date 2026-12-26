package cc.miaooo.waves.ordersync

import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.report.AmazonInventoryReportProperties
import cc.miaooo.waves.ordersync.report.MockInventoryReportProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication

/**
 * waves-order-sync（外部渠道集成中枢）服务入口（宿主机 8090 / 容器 8080）。
 *
 * - 与 Waves ERP 100% 通过 Kafka 异步解耦，不再启用 `@EnableFeignClients`。
 * - `@EnableScheduling` 由 [cc.miaooo.waves.ordersync.scheduler.SyncSchedulingConfig] 提供。
 */
@SpringBootApplication
@EnableConfigurationProperties(
    MockOrderProperties::class,
    MockInventoryReportProperties::class,
    AmazonInventoryReportProperties::class,
)
class WavesOrderSyncApplication

fun main(args: Array<String>) {
    runApplication<WavesOrderSyncApplication>(*args)
}
