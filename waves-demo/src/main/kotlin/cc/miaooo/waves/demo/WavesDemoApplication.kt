package cc.miaooo.waves.demo

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class WavesDemoApplication

fun main(args: Array<String>) {
    runApplication<WavesDemoApplication>(*args)
}
