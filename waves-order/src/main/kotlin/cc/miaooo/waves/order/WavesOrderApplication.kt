package cc.miaooo.waves.order

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesOrderApplication

fun main(args: Array<String>) {
    runApplication<WavesOrderApplication>(*args)
}
