package cc.miaooo.waves.trade

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType

@SpringBootApplication
@ComponentScan(
    basePackages = [
        "cc.miaooo.waves.trade",
        "cc.miaooo.waves.goods",
        "cc.miaooo.waves.order",
    ],
    excludeFilters = [
        ComponentScan.Filter(
            type = FilterType.ANNOTATION,
            classes = [SpringBootApplication::class],
        ),
    ],
)
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesTradeApplication

fun main(args: Array<String>) {
    runApplication<WavesTradeApplication>(*args)
}
