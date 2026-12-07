package cc.miaooo.waves.goods

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves.base.client"])
class WavesGoodsApplication

fun main(args: Array<String>) {
    runApplication<WavesGoodsApplication>(*args)
}
