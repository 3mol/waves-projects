package cc.miaooo.waves.supplychain

import cc.miaooo.waves.inventory.config.ChannelInventoryProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@ComponentScan(
    basePackages = [
        "cc.miaooo.waves.supplychain",
        "cc.miaooo.waves.inventory",
        "cc.miaooo.waves.purchase",
        "cc.miaooo.waves.transfer",
        "cc.miaooo.waves.logistics",
        "cc.miaooo.waves.settlement",
    ],
    excludeFilters = [
        ComponentScan.Filter(
            type = FilterType.ANNOTATION,
            classes = [SpringBootApplication::class],
        ),
    ],
)
@EnableScheduling
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
@EnableConfigurationProperties(ChannelInventoryProperties::class)
class WavesSupplyChainApplication

fun main(args: Array<String>) {
    runApplication<WavesSupplyChainApplication>(*args)
}
