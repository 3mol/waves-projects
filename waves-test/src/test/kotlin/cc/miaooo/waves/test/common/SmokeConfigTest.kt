package cc.miaooo.waves.test.common

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/**
 * Offline unit tests for [SmokeConfig], [SmokePhase], and [PersistenceSeedCodes].
 */
class SmokeConfigTest {

    @Test
    fun `expected databases contains all 12 persistent service databases`() {
        assertThat(SmokeConfig.EXPECTED_DATABASES).containsExactlyInAnyOrder(
            "waves_auth",
            "waves_base",
            "waves_goods",
            "waves_inventory",
            "waves_logistics",
            "waves_order",
            "waves_order_sync",
            "waves_purchase",
            "waves_settlement",
            "waves_stats",
            "waves_task",
            "waves_transfer",
        )
    }

    @Test
    fun `postgres and kafka defaults and system property overrides work`() {
        withSystemProperties(
            mapOf(
                "pg.host" to null,
                "pg.port" to null,
                "pg.user" to null,
                "pg.password" to null,
                "pg.admin.db" to null,
                "kafka.bootstrap.servers" to null,
            )
        ) {
            assertThat(SmokeConfig.PG_HOST).isEqualTo("localhost")
            assertThat(SmokeConfig.PG_PORT).isEqualTo(5432)
            assertThat(SmokeConfig.PG_USER).isEqualTo("waves")
            assertThat(SmokeConfig.PG_PASSWORD).isEqualTo("waves-pwd")
            assertThat(SmokeConfig.PG_ADMIN_DB).isEqualTo("waves")
            assertThat(SmokeConfig.pgJdbcUrl("waves_goods")).isEqualTo("jdbc:postgresql://localhost:5432/waves_goods")
            assertThat(SmokeConfig.KAFKA_BOOTSTRAP_SERVERS).isEqualTo("localhost:9092")
        }

        withSystemProperties(
            mapOf(
                "pg.host" to "127.0.0.1",
                "pg.port" to "15432",
                "pg.user" to "ci_user",
                "pg.password" to "ci_pwd",
                "pg.admin.db" to "postgres",
                "kafka.bootstrap.servers" to "127.0.0.1:19092",
            )
        ) {
            assertThat(SmokeConfig.PG_HOST).isEqualTo("127.0.0.1")
            assertThat(SmokeConfig.PG_PORT).isEqualTo(15432)
            assertThat(SmokeConfig.PG_USER).isEqualTo("ci_user")
            assertThat(SmokeConfig.PG_PASSWORD).isEqualTo("ci_pwd")
            assertThat(SmokeConfig.PG_ADMIN_DB).isEqualTo("postgres")
            assertThat(SmokeConfig.pgJdbcUrl("waves_order")).isEqualTo("jdbc:postgresql://127.0.0.1:15432/waves_order")
            assertThat(SmokeConfig.KAFKA_BOOTSTRAP_SERVERS).isEqualTo("127.0.0.1:19092")
        }
    }

    @Test
    fun `isDltTopic matches both Spring Kafka hyphen and dot suffixes case-insensitively`() {
        assertThat(SmokeConfig.isDltTopic("PlatformOrderReceived.DLT")).isTrue()
        assertThat(SmokeConfig.isDltTopic("PlatformOrderReceived-dlt")).isTrue()
        assertThat(SmokeConfig.isDltTopic("ShipmentCompleted.dlt")).isTrue()
        assertThat(SmokeConfig.isDltTopic("ShipmentCompleted-DLT")).isTrue()

        assertThat(SmokeConfig.isDltTopic("PlatformOrderReceived")).isFalse()
        assertThat(SmokeConfig.isDltTopic("ShipmentCompleted")).isFalse()
        assertThat(SmokeConfig.isDltTopic("dlt-events")).isFalse()
    }

    @Test
    fun `persistence seed codes derive deterministically and enforce warehouse VARCHAR 32 limit`() {
        val codes = PersistenceSeedCodes("ci-123-1")
        assertThat(codes.categoryCode).isEqualTo("CAT-ci-123-1")
        assertThat(codes.spuCode).isEqualTo("SPU-ci-123-1")
        assertThat(codes.skuCode).isEqualTo("SKU-ci-123-1")
        assertThat(codes.platformSku).isEqualTo("PSKU-ci-123-1")
        assertThat(codes.salesId).isEqualTo("SID-ci-123-1")
        assertThat(codes.warehouseCode).isEqualTo("WH-ci-123-1")
        assertThat(codes.inboundOrderCode).isEqualTo("IB-ci-123-1")
        assertThat(codes.inboundSourceCode).isEqualTo("SRC-ci-123-1")
        assertThat(codes.salesOrderCode).isEqualTo("SO-ci-123-1")
        assertThat(codes.platformOrderNo).isEqualTo("PORD-ci-123-1")
        assertThat(codes.fulfillmentOrderCode).isEqualTo("FO-ci-123-1")

        // 29-char seed produces WH- + 29 = 32 chars (boundary allowed)
        assertThat(PersistenceSeedCodes("a".repeat(29)).warehouseCode).hasSize(32)

        // 30-char seed produces WH- + 30 = 33 chars (exceeds VARCHAR(32))
        assertThatThrownBy { PersistenceSeedCodes("a".repeat(30)) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("VARCHAR(32)")
    }

    @Test
    fun `resolvePersistencePlan handles phases and required seed validation`() {
        withSystemProperties(mapOf("smoke.phase" to null, "smoke.seed.code" to null)) {
            val plan = SmokeConfig.resolvePersistencePlan()
            assertThat(plan.phase).isEqualTo(SmokePhase.ALL)
            assertThat(plan.codes.seed).startsWith("PSM-")
            assertThat(plan.codes.warehouseCode.length).isLessThanOrEqualTo(32)
        }

        withSystemProperties(mapOf("smoke.phase" to "all", "smoke.seed.code" to "manual-42")) {
            val plan = SmokeConfig.resolvePersistencePlan()
            assertThat(plan.phase).isEqualTo(SmokePhase.ALL)
            assertThat(plan.codes.seed).isEqualTo("manual-42")
        }

        withSystemProperties(mapOf("smoke.phase" to "SEED", "smoke.seed.code" to "ci-999-1")) {
            val plan = SmokeConfig.resolvePersistencePlan()
            assertThat(plan.phase).isEqualTo(SmokePhase.SEED)
            assertThat(plan.codes.seed).isEqualTo("ci-999-1")
        }

        withSystemProperties(mapOf("smoke.phase" to "verify", "smoke.seed.code" to "ci-999-1")) {
            val plan = SmokeConfig.resolvePersistencePlan()
            assertThat(plan.phase).isEqualTo(SmokePhase.VERIFY)
            assertThat(plan.codes.seed).isEqualTo("ci-999-1")
        }

        withSystemProperties(mapOf("smoke.phase" to "seed", "smoke.seed.code" to "  ")) {
            assertThatThrownBy { SmokeConfig.resolvePersistencePlan() }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("-Dsmoke.seed.code")
        }

        withSystemProperties(mapOf("smoke.phase" to "verify", "smoke.seed.code" to null)) {
            assertThatThrownBy { SmokeConfig.resolvePersistencePlan() }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("-Dsmoke.seed.code")
        }

        withSystemProperties(mapOf("smoke.phase" to "bogus", "smoke.seed.code" to "x")) {
            assertThatThrownBy { SmokeConfig.resolvePersistencePlan() }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("Unsupported smoke.phase")
        }
    }

    private fun withSystemProperties(overrides: Map<String, String?>, block: () -> Unit) {
        val previous = overrides.keys.associateWith { System.getProperty(it) }
        try {
            overrides.forEach { (k, v) ->
                if (v == null) System.clearProperty(k) else System.setProperty(k, v)
            }
            block()
        } finally {
            previous.forEach { (k, old) ->
                if (old == null) System.clearProperty(k) else System.setProperty(k, old)
            }
        }
    }
}
