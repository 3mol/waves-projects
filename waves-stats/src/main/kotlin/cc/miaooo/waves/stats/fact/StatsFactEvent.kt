package cc.miaooo.waves.stats.fact

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime

enum class CostMovementCategory {
    COGS,
    PURCHASE_IN,
    RETURN_OUT,
    ADJUSTMENT,
    OTHER,
}

enum class ProcurementFactType {
    INBOUND,
    RETURN,
    EXTRA_COST,
    PRICE_ADJUST,
}

enum class FulfillmentMilestoneType {
    SHIPMENT_COMPLETED,
    TRANSFER_COMPLETED,
}

/**
 * 领域无关、版本可控的标准化统计事实模型（ACL 反腐层唯一输出）。
 *
 * 所有上游异构 Kafka 领域事件必须先经纯函数 Translator 翻译为本 sealed interface 的子类，
 * 再统一落入 `stats_fact_journal` 并驱动 4 张预聚合宽表更新；
 * 后续若上游字段演化或需修正口径，可仅修改 Translator 或升级 `schemaVersion` 后执行重放。
 */
sealed interface StatsFactEvent {
    val eventId: String
    val factSeq: Int
    val factType: String
    val schemaVersion: Int
    val sourceTopic: String
    val aggregateId: String
    val occurredAt: LocalDateTime
    val statDate: LocalDate
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class SalesOrderItemFact(
    val platformSku: String,
    val quantity: Int,
    val unitPrice: BigDecimal,
    val amountBase: BigDecimal,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SalesOrderFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val salesOrderCode: String,
    val platformOrderNo: String,
    val salesPlatform: String,
    val shopCode: String,
    val orderCount: Int = 1,
    val items: List<SalesOrderItemFact>,
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "SALES_ORDER"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class RevenueRecognizedFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val sourceCode: String,
    val itemCode: String,
    val counterpartyCode: String,
    val amountBase: BigDecimal,
    val currencyCode: String,
    val taxAmountBase: BigDecimal,
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "REVENUE_RECOGNIZED"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class InventorySnapshotAfter(
    val onHandQty: Int,
    val totalCostBase: BigDecimal,
    val movingAvgUnitCost: BigDecimal,
    val ledgerSeq: Long,
    val projectionEpoch: Long,
    val snapshotVersion: Long,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class CostMovementFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val warehouseCode: String,
    val skuCode: String,
    val ledgerCode: String,
    val ledgerSeq: Long,
    val entryType: String,
    val category: CostMovementCategory,
    val qtyDelta: Int,
    val costDeltaBase: BigDecimal,
    val snapshotAfter: InventorySnapshotAfter? = null,
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "COST_MOVEMENT"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class ProcurementFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val supplierCode: String,
    val sourceCode: String,
    val itemCode: String,
    val procurementType: ProcurementFactType,
    val amountBase: BigDecimal,
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "PROCUREMENT"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class FreightExpenseFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val carrierCode: String,
    val sourceCode: String,
    val itemCode: String,
    val amountBase: BigDecimal,
    val currencyCode: String,
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "FREIGHT_EXPENSE"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@JsonIgnoreProperties(ignoreUnknown = true)
data class FulfillmentMilestoneFact(
    override val eventId: String,
    override val factSeq: Int = 0,
    override val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    override val sourceTopic: String,
    override val aggregateId: String,
    override val occurredAt: LocalDateTime,
    override val statDate: LocalDate,
    val milestoneType: FulfillmentMilestoneType,
    val referenceCode: String,
    val destinationWarehouseCode: String,
    val completedCount: Int = 1,
    val itemsQty: Int,
    val headFreightBase: BigDecimal = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
) : StatsFactEvent {
    @get:JsonIgnore
    override val factType: String = FACT_TYPE

    companion object {
        const val FACT_TYPE = "FULFILLMENT_MILESTONE"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
