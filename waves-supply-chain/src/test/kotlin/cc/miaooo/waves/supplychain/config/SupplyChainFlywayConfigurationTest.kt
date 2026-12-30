package cc.miaooo.waves.supplychain.config

import cc.miaooo.waves.eventing.flyway.DltSchemaMigrator
import cc.miaooo.waves.eventing.flyway.OutboxSchemaMigrator
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class SupplyChainFlywayConfigurationTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `migrates all five domain histories plus outbox and dlt idempotently`() {
        val domains = listOf("inventory", "purchase", "transfer", "logistics", "settlement")
        for (domain in domains) {
            val dir = tempDir.resolve("waves-$domain")
            Files.createDirectories(dir)
            Files.writeString(
                dir.resolve("V1__init.sql"),
                "CREATE TABLE pilot_${domain}_item (id BIGINT PRIMARY KEY);",
            )
        }

        val dbName = "sc_flyway_${UUID.randomUUID()}"
        val ds = DriverManagerDataSource(
            "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "sa",
            "",
        )
        val props = SupplyChainFlywayProperties(
            baseDir = tempDir.toAbsolutePath().toString(),
            additionalDomains = listOf("purchase", "transfer", "logistics", "settlement"),
        )
        val strategy = SupplyChainFlywayConfiguration().supplyChainFlywayMigrationStrategy(ds, props)
        val primaryFlyway = Flyway.configure()
            .dataSource(ds)
            .locations("filesystem:${tempDir.resolve("waves-inventory").toAbsolutePath()}")
            .table("flyway_inventory_schema_history")
            .baselineOnMigrate(true)
            .baselineVersion("0")
            .validateOnMigrate(true)
            .load()

        strategy.migrate(primaryFlyway)
        OutboxSchemaMigrator(ds).migrate(useTempFilesystem = false)
        DltSchemaMigrator(ds).migrate(useTempFilesystem = false)

        // Idempotent re-run
        strategy.migrate(primaryFlyway)
        OutboxSchemaMigrator(ds).migrate(useTempFilesystem = false)
        DltSchemaMigrator(ds).migrate(useTempFilesystem = false)

        val jdbc = JdbcTemplate(ds)
        for (domain in domains) {
            val count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_${domain}_schema_history WHERE version = '1' AND success = true",
                Int::class.java,
            )
            assertThat(count).isEqualTo(1)
        }
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_outbox_schema_history WHERE version = '1' AND success = true",
                Int::class.java,
            ),
        ).isEqualTo(1)
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_dlt_schema_history WHERE version = '1' AND success = true",
                Int::class.java,
            ),
        ).isEqualTo(1)
    }
}
