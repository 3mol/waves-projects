package cc.miaooo.waves.inventory

import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@EnableScheduling
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
@EnableConfigurationProperties(ChannelInventoryProperties::class)
class WavesInventoryApplication

fun main(args: Array<String>) {
    runApplication<WavesInventoryApplication>(*args)
}
