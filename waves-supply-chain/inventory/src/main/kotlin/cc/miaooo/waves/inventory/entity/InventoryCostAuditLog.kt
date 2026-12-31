package cc.miaooo.waves.inventory.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Audit Side：不可篡改审计日志（Append-Only + SHA-256 哈希链）。
 *
 * 不继承 BaseEntity，避免 @PrePersist 覆写已截断至微秒并参与哈希计算的 createdAt，
 * 保证 PostgreSQL TIMESTAMP 落库回读后 verifyChain 字节级一致。
 */
@Entity
@Table(
    name = "inventory_cost_audit_log",
    uniqueConstraints = [UniqueConstraint(columnNames = ["audit_code"])],
)
class InventoryCostAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "audit_code", nullable = false, length = 64)
    var auditCode: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "action_type", nullable = false, length = 32)
    var actionType: String = ""

    @Column(name = "adjustment_code", length = 64)
    var adjustmentCode: String? = null

    @Column(name = "ledger_id")
    var ledgerId: Long? = null

    @Column(name = "source_doc_type", nullable = false, length = 32)
    var sourceDocType: String = ""

    @Column(name = "source_doc_code", nullable = false, length = 128)
    var sourceDocCode: String = ""

    @Column(name = "before_snapshot_json", nullable = false, columnDefinition = "TEXT")
    var beforeSnapshotJson: String = "{}"

    @Column(name = "after_snapshot_json", nullable = false, columnDefinition = "TEXT")
    var afterSnapshotJson: String = "{}"

    @Column(name = "delta_qty", nullable = false)
    var deltaQty: Int = 0

    @Column(name = "delta_cost_base", nullable = false, precision = 19, scale = 4)
    var deltaCostBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "variance_amount_base", nullable = false, precision = 19, scale = 4)
    var varianceAmountBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "reason_code", nullable = false, length = 64)
    var reasonCode: String = ""

    @Column(name = "reason_detail", nullable = false, length = 500)
    var reasonDetail: String = ""

    @Column(name = "operator_id", nullable = false, length = 64)
    var operatorId: String = "SYSTEM"

    @Column(name = "operator_name", length = 128)
    var operatorName: String? = null

    @Column(name = "trace_id", length = 64)
    var traceId: String? = null

    @Column(name = "prev_hash", nullable = false, length = 64)
    var prevHash: String = ""

    @Column(name = "record_hash", nullable = false, length = 64)
    var recordHash: String = ""

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS)

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = createdAt
}
