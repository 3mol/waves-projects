package cc.miaooo.waves.goods.sourcing.config

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.stereotype.Component
import java.math.BigDecimal

@Component
@ConfigurationProperties(prefix = "waves.sourcing")
class SourcingProperties {
    var apify: ApifyProperties = ApifyProperties()
    var media: SourcingMediaProperties = SourcingMediaProperties()
    var pollIntervalMs: Long = 3000L
    var pollEnabled: Boolean = true
    var jobTimeoutMinutes: Long = 10L

    class ApifyProperties {
        var token: String = ""
        var baseUrl: String = "https://api.apify.com"
        var actorId: String = "yHe7GnwvfbSjFsGfW"
        var maxUrlsPerJob: Int = 20
        var maxChargeUsd: BigDecimal = BigDecimal("0.20")
    }

    class SourcingMediaProperties {
        var defaultUploader: String = "BASE_ASSET"
        var maxFileSizeMb: Int = 10
        var maxImagesPerOffer: Int = 30
        var connectTimeoutMs: Int = 5000
        var readTimeoutMs: Int = 15000
        var downloadConcurrency: Int = 4
    }
}
