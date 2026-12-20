package cc.miaooo.waves.test.common

/**
 * Execution phase for [cc.miaooo.waves.test.smoke.PersistenceVerifySmokeTest]:
 * - [SEED]: write persistence fixture records and immediately verify them.
 * - [VERIFY]: read-only verification against pre-seeded data (e.g. after container restart).
 * - [ALL]: seed and verify in a single run (default for standalone `db-smoke`).
 */
enum class SmokePhase {
    SEED,
    VERIFY,
    ALL,
    ;

    companion object {
        fun parse(raw: String?): SmokePhase {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return ALL
            return when (normalized) {
                "seed" -> SEED
                "verify" -> VERIFY
                "all" -> ALL
                else -> throw IllegalArgumentException(
                    "Unsupported smoke.phase '$raw'; expected one of: seed, verify, all"
                )
            }
        }
    }
}

/**
 * Deterministic business codes derived from a single `-Dsmoke.seed.code` value so the
 * seed phase and post-restart verify phase address the exact same records without state files.
 */
data class PersistenceSeedCodes(val seed: String) {
    init {
        require(seed.isNotBlank()) { "smoke.seed.code must not be blank" }
    }

    val categoryCode: String = "CAT-$seed"
    val spuCode: String = "SPU-$seed"
    val skuCode: String = "SKU-$seed"
    val platformSku: String = "PSKU-$seed"
    val salesId: String = "SID-$seed"
    val warehouseCode: String = "WH-$seed"
    val inboundOrderCode: String = "IB-$seed"
    val inboundSourceCode: String = "SRC-$seed"
    val salesOrderCode: String = "SO-$seed"
    val platformOrderNo: String = "PORD-$seed"
    val fulfillmentOrderCode: String = "FO-$seed"

    init {
        // fulfillment_order.warehouse_code is VARCHAR(32) in db/migration/waves-order/V1__init_schema.sql
        require(warehouseCode.length <= 32) {
            "Derived warehouseCode '$warehouseCode' exceeds VARCHAR(32); keep -Dsmoke.seed.code <= 29 chars"
        }
    }
}

data class PersistencePlan(
    val phase: SmokePhase,
    val codes: PersistenceSeedCodes,
)

/**
 * Configuration for `@Tag("db-smoke")` tests. System property overrides mirror [ServiceUrls]
 * so CI and local environments with custom ports can configure PostgreSQL, Kafka, and seed codes.
 */
object SmokeConfig {
    val EXPECTED_DATABASES: List<String> = listOf(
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

    val PG_HOST: String
        get() = System.getProperty("pg.host", "localhost").trim()

    val PG_PORT: Int
        get() = System.getProperty("pg.port", "5432").trim().toInt()

    val PG_USER: String
        get() = System.getProperty("pg.user", "waves")

    val PG_PASSWORD: String
        get() = System.getProperty("pg.password", "waves-pwd")

    val PG_ADMIN_DB: String
        get() = System.getProperty("pg.admin.db", "waves").trim()

    fun pgJdbcUrl(database: String): String = "jdbc:postgresql://$PG_HOST:$PG_PORT/$database"

    val KAFKA_BOOTSTRAP_SERVERS: String
        get() = System.getProperty("kafka.bootstrap.servers", "localhost:9092").trim()

    /**
     * Spring Kafka 3.x `DeadLetterPublishingRecoverer` defaults to `<topic>-dlt`, while
     * earlier docs and configs refer to `<topic>.DLT`. Match both case-insensitively.
     */
    fun isDltTopic(topic: String): Boolean =
        topic.endsWith(".DLT", ignoreCase = true) || topic.endsWith("-dlt", ignoreCase = true)

    val SMOKE_SEED_CODE: String?
        get() = System.getProperty("smoke.seed.code")?.trim()?.takeIf { it.isNotEmpty() }

    val SMOKE_PHASE: SmokePhase
        get() = SmokePhase.parse(System.getProperty("smoke.phase"))

    fun generateSeedCode(): String {
        val randomSuffix = (1..4).map { ('a'..'z').random() }.joinToString("")
        return "PSM-${System.currentTimeMillis().toString(36)}$randomSuffix"
    }

    fun resolvePersistencePlan(): PersistencePlan {
        val phase = SMOKE_PHASE
        val seed = when (phase) {
            SmokePhase.SEED -> SMOKE_SEED_CODE ?: throw IllegalArgumentException(
                "-Dsmoke.seed.code is required when -Dsmoke.phase=seed so the post-restart verify phase can query the same records"
            )
            SmokePhase.VERIFY -> SMOKE_SEED_CODE ?: throw IllegalArgumentException(
                "-Dsmoke.seed.code is required when -Dsmoke.phase=verify"
            )
            SmokePhase.ALL -> SMOKE_SEED_CODE ?: generateSeedCode()
        }
        return PersistencePlan(phase, PersistenceSeedCodes(seed))
    }
}
