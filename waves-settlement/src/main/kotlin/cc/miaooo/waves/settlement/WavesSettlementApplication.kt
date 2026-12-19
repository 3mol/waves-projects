package cc.miaooo.waves.settlement

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves.base.client"])
class WavesSettlementApplication

fun main(args: Array<String>) {
    runApplication<WavesSettlementApplication>(*args)
}
