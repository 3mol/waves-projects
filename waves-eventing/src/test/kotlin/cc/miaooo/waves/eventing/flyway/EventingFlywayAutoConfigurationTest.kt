package cc.miaooo.waves.eventing.flyway

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.jdbc.core.JdbcTemplate
import java.util.UUID
import javax.sql.DataSource

class EventingFlywayAutoConfigurationTest {

    @Test
    fun `migrates outbox_event table onto empty database cleanly`() {
        val dbName = "flyway_empty_${UUID.randomUUID()}"
        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    DataSourceAutoConfiguration::class.java,
                    EventingFlywayAutoConfiguration::class.java,
                ),
            )
            .withPropertyValues(
                "spring.datasource.url=jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "waves.eventing.outbox.enabled=true",
            )
            .run { context ->
                assertThat(context).hasSingleBean(OutboxSchemaMigrator::class.java)
                val jdbc = JdbcTemplate(context.getBean(DataSource::class.java))
                val tables = jdbc.queryForList(
                    "SELECT table_name FROM information_schema.tables WHERE LOWER(table_schema) = 'public'",
                    String::class.java,
                ).map { it.lowercase() }
                assertThat(tables).contains("outbox_event", "flyway_outbox_schema_history")

                val successCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM flyway_outbox_schema_history WHERE version = '1' AND success = TRUE",
                    Long::class.javaObjectType,
                )
                assertThat(successCount ?: 0L).isEqualTo(1L)
            }
    }

    @Test
    fun `baselines at version 0 when business schema already exists without disturbing business history`() {
        val dbName = "flyway_biz_${UUID.randomUUID()}"
        val url = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"

        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    DataSourceAutoConfiguration::class.java,
                    EventingFlywayAutoConfiguration::class.java,
                ),
            )
            .withBean(
                "flywayInitializer",
                FlywayMigrationInitializer::class.java,
                java.util.function.Supplier {
                    // 模拟业务服务先行建好业务表与 flyway_schema_history
                    val bizDs = org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", "")
                    val bizFlyway = Flyway.configure()
                        .dataSource(bizDs)
                        .table("flyway_schema_history")
                        .baselineOnMigrate(true)
                        .load()
                    JdbcTemplate(bizDs).execute("CREATE TABLE demo_business_doc (id BIGINT PRIMARY KEY, code VARCHAR(32))")
                    FlywayMigrationInitializer(bizFlyway) {
                        // 确保已存在业务表后再执行
                        bizFlyway.baseline()
                    }
                },
            )
            .withPropertyValues(
                "spring.datasource.url=$url",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "waves.eventing.outbox.enabled=true",
            )
            .run { context ->
                val jdbc = JdbcTemplate(context.getBean(DataSource::class.java))
                val bizTables = jdbc.queryForList(
                    "SELECT table_name FROM information_schema.tables WHERE LOWER(table_schema) = 'public'",
                    String::class.java,
                ).map { it.lowercase() }
                assertThat(bizTables).contains("demo_business_doc", "flyway_schema_history", "outbox_event", "flyway_outbox_schema_history")

                val versions = jdbc.queryForList(
                    "SELECT version FROM flyway_outbox_schema_history WHERE version IS NOT NULL AND success = TRUE ORDER BY installed_rank",
                    String::class.java,
                )
                assertThat(versions).containsExactly("0", "1")
            }
    }

    @Test
    fun `migrates dead_letter_event table cleanly alongside business schema and outbox history`() {
        val dbName = "flyway_dlt_${UUID.randomUUID()}"
        val url = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"

        ApplicationContextRunner()
            .withConfiguration(
                AutoConfigurations.of(
                    DataSourceAutoConfiguration::class.java,
                    EventingFlywayAutoConfiguration::class.java,
                ),
            )
            .withBean(
                "flywayInitializer",
                FlywayMigrationInitializer::class.java,
                java.util.function.Supplier {
                    val bizDs = org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", "")
                    val bizFlyway = Flyway.configure()
                        .dataSource(bizDs)
                        .table("flyway_schema_history")
                        .baselineOnMigrate(true)
                        .load()
                    JdbcTemplate(bizDs).execute("CREATE TABLE biz_table (id BIGINT PRIMARY KEY)")
                    FlywayMigrationInitializer(bizFlyway) {
                        bizFlyway.baseline()
                    }
                },
            )
            .withPropertyValues(
                "spring.datasource.url=$url",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "waves.eventing.outbox.enabled=true",
                "waves.eventing.dlt.archive.enabled=true",
            )
            .run { context ->
                assertThat(context).hasSingleBean(OutboxSchemaMigrator::class.java)
                assertThat(context).hasSingleBean(DltSchemaMigrator::class.java)
                val jdbc = JdbcTemplate(context.getBean(DataSource::class.java))
                val tables = jdbc.queryForList(
                    "SELECT table_name FROM information_schema.tables WHERE LOWER(table_schema) = 'public'",
                    String::class.java,
                ).map { it.lowercase() }
                assertThat(tables).contains(
                    "biz_table",
                    "flyway_schema_history",
                    "outbox_event",
                    "flyway_outbox_schema_history",
                    "dead_letter_event",
                    "flyway_dlt_schema_history",
                )

                val dltVersions = jdbc.queryForList(
                    "SELECT version FROM flyway_dlt_schema_history WHERE version IS NOT NULL AND success = TRUE ORDER BY installed_rank",
                    String::class.java,
                )
                assertThat(dltVersions).containsExactly("0", "1")
            }
    }

    @Test
    fun `native-safe filesystem migration applies outbox and dlt sql and cleans temp directory`() {
        val dbName = "ev_flyway_native_${UUID.randomUUID()}"
        val url = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
        val ds = org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", "")

        var capturedTempDir: java.nio.file.Path? = null
        NativeSafeFlywayLocations.withLocations(
            classpathDir = "db/migration/waves-eventing/outbox",
            knownScripts = listOf("V1__create_outbox_event.sql"),
            useTempFilesystem = true,
        ) { location ->
            assertThat(location).startsWith("filesystem:")
            capturedTempDir = java.nio.file.Path.of(location.removePrefix("filesystem:"))
            assertThat(capturedTempDir!!.resolve("V1__create_outbox_event.sql")).exists()
            location
        }
        assertThat(capturedTempDir).doesNotExist()

        OutboxSchemaMigrator(ds).migrate(useTempFilesystem = true)
        DltSchemaMigrator(ds).migrate(useTempFilesystem = true)

        val jdbc = JdbcTemplate(ds)
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_outbox_schema_history WHERE version = '1' AND success = TRUE",
                Int::class.java,
            ),
        ).isEqualTo(1)
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_dlt_schema_history WHERE version = '1' AND success = TRUE",
                Int::class.java,
            ),
        ).isEqualTo(1)
    }
}
