package cc.miaooo.waves.trade.config

import org.springframework.boot.autoconfigure.domain.EntityScan
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.data.jpa.repository.config.EnableJpaRepositories

@Configuration(proxyBeanMethods = false)
@Profile("db")
@EntityScan(
    basePackages = [
        "cc.miaooo.waves.goods",
        "cc.miaooo.waves.order",
    ],
)
@EnableJpaRepositories(
    basePackages = [
        "cc.miaooo.waves.goods",
        "cc.miaooo.waves.order",
    ],
)
class TradeJpaConfiguration
