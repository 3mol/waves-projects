package cc.miaooo.waves.purchase

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesPurchaseApplication

fun main(args: Array<String>) {
    runApplication<WavesPurchaseApplication>(*args)
}
