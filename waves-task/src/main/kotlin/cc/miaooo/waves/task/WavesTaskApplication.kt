package cc.miaooo.waves.task

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.scheduling.annotation.EnableAsync

/**
 * waves-task 服务入口（port 8091）。
 *
 * - [EnableFeignClients] 限定扫描 goods-client 包；接入更多业务 client 时按需扩展。
 * - [EnableAsync] 由 [cc.miaooo.waves.task.service.TaskAsyncConfig] 提供，不在此重复声明。
 */
@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves.goods.client"])
@EnableAsync
class WavesTaskApplication

fun main(args: Array<String>) {
    runApplication<WavesTaskApplication>(*args)
}
