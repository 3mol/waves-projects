package cc.miaooo.waves.supplychain.config

import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import javax.sql.DataSource

@ConfigurationProperties(prefix = "waves.supply-chain.flyway")
data class SupplyChainFlywayProperties(
    var baseDir: String = "/app/db/migration",
    var additionalDomains: List<String> = listOf("purchase", "transfer", "logistics", "settlement"),
)

@Configuration(proxyBeanMethods = false)
@Profile("db")
@EnableConfigurationProperties(SupplyChainFlywayProperties::class)
class SupplyChainFlywayConfiguration {

    private val log = LoggerFactory.getLogger(javaClass)

    @Bean
    fun supplyChainFlywayMigrationStrategy(
        dataSource: DataSource,
        properties: SupplyChainFlywayProperties,
    ): FlywayMigrationStrategy = FlywayMigrationStrategy { primaryFlyway ->
        val primaryResult = primaryFlyway.migrate()
        log.info(
            "waves-supply-chain primary Flyway (inventory) migration done: executed={}, target={}",
            primaryResult.migrationsExecuted,
            primaryResult.targetSchemaVersion,
        )

        val baseDir = properties.baseDir.trimEnd('/')
        for (domain in properties.additionalDomains) {
            val trimmed = domain.trim()
            if (trimmed.isEmpty()) continue
            val location = "filesystem:$baseDir/waves-$trimmed"
            val historyTable = "flyway_${trimmed}_schema_history"
            val result = Flyway.configure()
                .dataSource(dataSource)
                .locations(location)
                .table(historyTable)
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .load()
                .migrate()
            log.info(
                "waves-supply-chain domain Flyway ({}) migration done: table={}, executed={}, target={}",
                trimmed,
                historyTable,
                result.migrationsExecuted,
                result.targetSchemaVersion,
            )
        }
    }
}
