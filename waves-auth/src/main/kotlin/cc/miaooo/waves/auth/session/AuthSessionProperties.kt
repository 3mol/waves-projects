package cc.miaooo.waves.auth.session

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "waves.auth.session")
class AuthSessionProperties {
    var store: String = "in-memory"
    var ttlSeconds: Long = 28_800L
    var maxLifetimeSeconds: Long = 604_800L
    var slidingRenewThresholdSeconds: Long = 1_800L
    var authzCacheTtlSeconds: Long = 1_800L
    var loginFailMaxAttempts: Int = 5
    var loginFailLockSeconds: Long = 900L
    var cookieSecure: Boolean = false
}

@ConfigurationProperties(prefix = "waves.auth.bootstrap")
class AuthBootstrapProperties {
    var adminPassword: String = "Admin@123456"
    var operatorPassword: String = "Operator@123456"
    var viewerPassword: String = "Viewer@123456"
}
