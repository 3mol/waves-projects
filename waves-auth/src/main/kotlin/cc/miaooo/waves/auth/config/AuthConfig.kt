package cc.miaooo.waves.auth.config

import cc.miaooo.waves.auth.session.AuthBootstrapProperties
import cc.miaooo.waves.auth.session.AuthSessionProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Clock

@Configuration
@EnableConfigurationProperties(AuthSessionProperties::class, AuthBootstrapProperties::class)
class AuthConfig {

    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun authClock(): Clock = Clock.systemUTC()
}
