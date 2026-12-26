package cc.miaooo.waves.test.smoke

import cc.miaooo.waves.test.common.SmokeConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.Properties

/**
 * PostgreSQL & Flyway 冒烟校验（#62）：
 * 1. 验证 12 个持久化服务库均已创建。
 * 2. 验证每个库的 `flyway_schema_history` 均存在有效迁移记录且全部 `success = true`。
 */
@Tag("db-smoke")
class DatabaseFlywaySmokeTest {

    private fun jdbcProps(): Properties = Properties().apply {
        setProperty("user", SmokeConfig.PG_USER)
        setProperty("password", SmokeConfig.PG_PASSWORD)
        setProperty("connectTimeout", "5")
        setProperty("socketTimeout", "10")
    }

    @Test
    fun `all 12 service databases exist in PostgreSQL`() {
        val actualDatabases = mutableSetOf<String>()
        DriverManager.getConnection(SmokeConfig.pgJdbcUrl(SmokeConfig.PG_ADMIN_DB), jdbcProps()).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT datname FROM pg_database WHERE datistemplate = false").use { rs ->
                    while (rs.next()) {
                        actualDatabases.add(rs.getString("datname"))
                    }
                }
            }
        }

        assertThat(actualDatabases)
            .containsAll(SmokeConfig.EXPECTED_DATABASES)
    }

    @Test
    fun `all 12 service databases have successful Flyway migration history`() {
        val failures = mutableListOf<String>()

        for (db in SmokeConfig.EXPECTED_DATABASES) {
            try {
                DriverManager.getConnection(SmokeConfig.pgJdbcUrl(db), jdbcProps()).use { conn ->
                    conn.createStatement().use { stmt ->
                        stmt.executeQuery(
                            """
                            SELECT installed_rank, version, description, script, success
                            FROM flyway_schema_history
                            ORDER BY installed_rank
                            """.trimIndent()
                        ).use { rs ->
                            var rowCount = 0
                            var versionedCount = 0
                            while (rs.next()) {
                                rowCount++
                                val rank = rs.getInt("installed_rank")
                                val version = rs.getString("version")
                                val script = rs.getString("script")
                                val success = rs.getBoolean("success")
                                if (!version.isNullOrBlank()) {
                                    versionedCount++
                                }
                                if (!success) {
                                    failures.add("$db: migration rank=$rank version=$version script=$script has success=false")
                                }
                            }
                            if (rowCount == 0) {
                                failures.add("$db: flyway_schema_history is empty")
                            } else if (versionedCount == 0) {
                                failures.add("$db: flyway_schema_history has no versioned migrations (rows=$rowCount)")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failures.add("$db: failed to query flyway_schema_history (${e.javaClass.simpleName}: ${e.message})")
            }
        }

        assertThat(failures)
            .overridingErrorMessage("Flyway schema validation failures:\n%s", failures.joinToString("\n"))
            .isEmpty()
    }

    @Test
    fun `outbox and dlt unified Flyway schema histories exist on enabled databases`() {
        val outboxDbs = listOf(
            "waves_goods",
            "waves_inventory",
            "waves_order",
            "waves_order_sync",
            "waves_purchase",
            "waves_logistics",
            "waves_transfer",
        )
        val dltDbs = listOf(
            "waves_goods",
            "waves_inventory",
            "waves_order",
            "waves_order_sync",
            "waves_settlement",
            "waves_stats",
            "waves_transfer",
        )
        val failures = mutableListOf<String>()

        for (db in outboxDbs) {
            verifyHistoryTable(db, "flyway_outbox_schema_history", failures)
        }
        for (db in dltDbs) {
            verifyHistoryTable(db, "flyway_dlt_schema_history", failures)
        }

        assertThat(failures)
            .overridingErrorMessage("Unified eventing Flyway schema validation failures:\n%s", failures.joinToString("\n"))
            .isEmpty()
    }

    private fun verifyHistoryTable(db: String, tableName: String, failures: MutableList<String>) {
        try {
            DriverManager.getConnection(SmokeConfig.pgJdbcUrl(db), jdbcProps()).use { conn ->
                conn.createStatement().use { stmt ->
                    stmt.executeQuery(
                        """
                        SELECT COUNT(*) AS cnt
                        FROM $tableName
                        WHERE version = '1' AND success = TRUE
                        """.trimIndent()
                    ).use { rs ->
                        if (!rs.next() || rs.getInt("cnt") < 1) {
                            failures.add("$db: $tableName missing successful version='1' migration")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            failures.add("$db: failed to query $tableName (${e.javaClass.simpleName}: ${e.message})")
        }
    }
}
