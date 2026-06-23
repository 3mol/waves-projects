package cc.miaooo.waves.logistics

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesLogisticsApplication

fun main(args: Array<String>) {
    runApplication<WavesLogisticsApplication>(*args)
}
