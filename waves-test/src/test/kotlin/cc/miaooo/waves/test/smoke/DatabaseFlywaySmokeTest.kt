package cc.miaooo.waves.test.smoke

import cc.miaooo.waves.test.common.SmokeConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.Properties

/**
 * PostgreSQL & Flyway 冒烟校验：
 * 1. 验证 7 个持久化部署单元数据库均已创建。
 * 2. 验证每个库的 Flyway 历史表均存在有效迁移记录且全部 `success = true`
 *    （`waves_trade` 与 `waves_supply_chain` 按域校验独立 `flyway_<domain>_schema_history` 表）。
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
    fun `all 7 service databases exist in PostgreSQL`() {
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
    fun `all 7 service databases have successful Flyway migration history`() {
        val expectedHistoryTables = mapOf(
            "waves_auth" to listOf("flyway_schema_history"),
            "waves_base" to listOf("flyway_schema_history"),
            "waves_trade" to listOf("flyway_goods_schema_history", "flyway_order_schema_history"),
            "waves_supply_chain" to listOf(
                "flyway_inventory_schema_history",
                "flyway_purchase_schema_history",
                "flyway_transfer_schema_history",
                "flyway_logistics_schema_history",
                "flyway_settlement_schema_history",
            ),
            "waves_connector" to listOf("flyway_schema_history"),
            "waves_stats" to listOf("flyway_schema_history"),
            "waves_task" to listOf("flyway_schema_history"),
        )
        val failures = mutableListOf<String>()

        for ((db, tables) in expectedHistoryTables) {
            try {
                DriverManager.getConnection(SmokeConfig.pgJdbcUrl(db), jdbcProps()).use { conn ->
                    for (table in tables) {
                        conn.createStatement().use { stmt ->
                            stmt.executeQuery(
                                """
                                SELECT installed_rank, version, description, script, success
                                FROM $table
                                ORDER BY installed_rank
                                """.trimIndent(),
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
                                        failures.add("$db.$table: migration rank=$rank version=$version script=$script has success=false")
                                    }
                                }
                                if (rowCount == 0) {
                                    failures.add("$db.$table: history table is empty")
                                } else if (versionedCount == 0) {
                                    failures.add("$db.$table: history table has no versioned migrations (rows=$rowCount)")
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failures.add("$db: failed to query Flyway schema history (${e.javaClass.simpleName}: ${e.message})")
            }
        }

        assertThat(failures)
            .overridingErrorMessage("Flyway schema validation failures:\n%s", failures.joinToString("\n"))
            .isEmpty()
    }

    @Test
    fun `outbox and dlt unified Flyway schema histories exist on enabled databases`() {
        val outboxDbs = listOf(
            "waves_base",
            "waves_trade",
            "waves_supply_chain",
            "waves_connector",
        )
        val dltDbs = listOf(
            "waves_trade",
            "waves_supply_chain",
            "waves_connector",
            "waves_stats",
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
                        """.trimIndent(),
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
