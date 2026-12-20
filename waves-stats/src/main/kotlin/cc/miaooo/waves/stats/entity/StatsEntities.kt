package cc.miaooo.waves.stats.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

enum class SkuDimensionType {
    PLATFORM_SKU,
    SKU,
}

@Entity
@Table(
    name = "stats_fact_journal",
    uniqueConstraints = [UniqueConstraint(columnNames = ["event_id", "fact_seq"])],
)
class StatsFactJournal {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "event_id", nullable = false, length = 128)
    var eventId: String = ""

    @Column(name = "fact_seq", nullable = false)
    var factSeq: Int = 0

    @Column(name = "fact_type", nullable = false, length = 32)
    var factType: String = ""

    @Column(name = "schema_version", nullable = false)
    var schemaVersion: Int = 1

    @Column(name = "source_topic", nullable = false, length = 64)
    var sourceTopic: String = ""

    @Column(name = "aggregate_id", nullable = false, length = 128)
    var aggregateId: String = ""

    @Column(name = "stat_date", nullable = false)
    var statDate: LocalDate = LocalDate.now()

    @Column(name = "occurred_at", nullable = false)
    var occurredAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "fact_payload_json", nullable = false, columnDefinition = "TEXT")
    var factPayloadJson: String = "{}"

    @Column(name = "created_at", nullable = false)
    var createdAt: LocalDateTime = LocalDateTime.now()
}

@Entity
@Table(name = "stats_daily_overview")
class StatsDailyOverview {
    @Id
    @Column(name = "stat_date", nullable = false)
    var statDate: LocalDate = LocalDate.now()

    @Column(name = "order_count", nullable = false)
    var orderCount: Int = 0

    @Column(name = "order_units", nullable = false)
    var orderUnits: Int = 0

    @Column(name = "gmv_estimate_base", nullable = false, precision = 19, scale = 4)
    var gmvEstimateBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "receivable_base", nullable = false, precision = 19, scale = 4)
    var receivableBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "cogs_base", nullable = false, precision = 19, scale = 4)
    var cogsBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "freight_base", nullable = false, precision = 19, scale = 4)
    var freightBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "purchase_in_base", nullable = false, precision = 19, scale = 4)
    var purchaseInBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "purchase_return_base", nullable = false, precision = 19, scale = 4)
    var purchaseReturnBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "extra_cost_base", nullable = false, precision = 19, scale = 4)
    var extraCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "price_adjust_base", nullable = false, precision = 19, scale = 4)
    var priceAdjustBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "cost_adjust_base", nullable = false, precision = 19, scale = 4)
    var costAdjustBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "shipments_completed_count", nullable = false)
    var shipmentsCompletedCount: Int = 0

    @Column(name = "transfers_completed_count", nullable = false)
    var transfersCompletedCount: Int = 0

    @Column(name = "transfer_items_qty", nullable = false)
    var transferItemsQty: Int = 0

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}

@Entity
@Table(
    name = "stats_daily_shop_sales",
    uniqueConstraints = [UniqueConstraint(columnNames = ["stat_date", "sales_platform", "shop_code"])],
)
class StatsDailyShopSales {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "stat_date", nullable = false)
    var statDate: LocalDate = LocalDate.now()

    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Column(name = "order_count", nullable = false)
    var orderCount: Int = 0

    @Column(name = "order_units", nullable = false)
    var orderUnits: Int = 0

    @Column(name = "gmv_estimate_base", nullable = false, precision = 19, scale = 4)
    var gmvEstimateBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}

@Entity
@Table(
    name = "stats_daily_sku_sales",
    uniqueConstraints = [UniqueConstraint(columnNames = ["stat_date", "dimension_type", "sku_key"])],
)
class StatsDailySkuSales {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "stat_date", nullable = false)
    var statDate: LocalDate = LocalDate.now()

    @Enumerated(EnumType.STRING)
    @Column(name = "dimension_type", nullable = false, length = 16)
    var dimensionType: SkuDimensionType = SkuDimensionType.PLATFORM_SKU

    @Column(name = "sku_key", nullable = false, length = 128)
    var skuKey: String = ""

    @Column(name = "sales_qty", nullable = false)
    var salesQty: Int = 0

    @Column(name = "revenue_base", nullable = false, precision = 19, scale = 4)
    var revenueBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "cogs_base", nullable = false, precision = 19, scale = 4)
    var cogsBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "adjust_base", nullable = false, precision = 19, scale = 4)
    var adjustBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}

@Entity
@Table(
    name = "stats_inventory_valuation_snapshot",
    uniqueConstraints = [UniqueConstraint(columnNames = ["warehouse_code", "sku_code"])],
)
class StatsInventoryValuationSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "on_hand_qty", nullable = false)
    var onHandQty: Int = 0

    @Column(name = "total_cost_base", nullable = false, precision = 19, scale = 4)
    var totalCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "moving_avg_unit_cost", nullable = false, precision = 19, scale = 6)
    var movingAvgUnitCost: BigDecimal = BigDecimal.ZERO

    @Column(name = "last_ledger_seq", nullable = false)
    var lastLedgerSeq: Long = 0L

    @Column(name = "projection_epoch", nullable = false)
    var projectionEpoch: Long = 1L

    @Column(name = "snapshot_version", nullable = false)
    var snapshotVersion: Long = 0L

    @Column(name = "last_event_at", nullable = false)
    var lastEventAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}
