package cc.miaooo.waves.ordersync

import cc.miaooo.waves.ordersync.impl.mock.MockOrderProperties
import cc.miaooo.waves.ordersync.report.InventoryReportProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

/**
 * waves-order-sync 服务入口（port 8090）。
 *
 * - [EnableConfigurationProperties] 显式声明 [MockOrderProperties] 与 [InventoryReportProperties]；新增平台同步器的 properties
 *   按同样方式追加。
 * - [EnableFeignClients] 限定扫描 `cc.miaooo.waves.goods.client`，避免误装配其他客户端。
 * - `@EnableScheduling` 由 [cc.miaooo.waves.ordersync.scheduler.SyncSchedulingConfig] 提供，
 *   不在此重复声明。
 */
@SpringBootApplication
@EnableConfigurationProperties(MockOrderProperties::class, InventoryReportProperties::class)
@EnableFeignClients(basePackages = ["cc.miaooo.waves.goods.client"])
class WavesOrderSyncApplication

fun main(args: Array<String>) {
    runApplication<WavesOrderSyncApplication>(*args)
}
