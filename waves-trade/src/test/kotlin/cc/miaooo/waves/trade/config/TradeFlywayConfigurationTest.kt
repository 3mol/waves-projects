package cc.miaooo.waves.trade.config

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

class TradeFlywayConfigurationTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `migrates goods and order domain histories plus outbox and dlt idempotently`() {
        val domains = listOf("goods", "order")
        for (domain in domains) {
            val dir = tempDir.resolve("waves-$domain")
            Files.createDirectories(dir)
            Files.writeString(
                dir.resolve("V1__init.sql"),
                "CREATE TABLE trade_${domain}_item (id BIGINT PRIMARY KEY);",
            )
        }

        val dbName = "trade_flyway_${UUID.randomUUID()}"
        val ds = DriverManagerDataSource(
            "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "sa",
            "",
        )
        val props = TradeFlywayProperties(
            baseDir = tempDir.toAbsolutePath().toString(),
            additionalDomains = listOf("order"),
        )
        val strategy = TradeFlywayConfiguration().tradeFlywayMigrationStrategy(ds, props)
        val primaryFlyway = Flyway.configure()
            .dataSource(ds)
            .locations("filesystem:${tempDir.resolve("waves-goods").toAbsolutePath()}")
            .table("flyway_goods_schema_history")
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
