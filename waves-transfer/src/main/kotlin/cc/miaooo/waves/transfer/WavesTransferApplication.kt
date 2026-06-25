package cc.miaooo.waves.transfer

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.cloud.openfeign.EnableFeignClients

@SpringBootApplication
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])
class WavesTransferApplication

fun main(args: Array<String>) {
    runApplication<WavesTransferApplication>(*args)
}
