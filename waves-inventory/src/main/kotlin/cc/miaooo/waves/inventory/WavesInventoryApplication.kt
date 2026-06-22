package cc.miaooo.waves.inventory

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesInventoryApplication

fun main(args: Array<String>) {
    runApplication<WavesInventoryApplication>(*args)
}
