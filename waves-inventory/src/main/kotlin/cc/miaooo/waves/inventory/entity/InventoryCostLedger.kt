package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.CostLedgerEntryType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Write Side：不可变成本凭证流（Append-Only 唯一事实源）。
 */
@Entity
@Table(
    name = "inventory_cost_ledger",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["ledger_code"]),
        UniqueConstraint(columnNames = ["idempotency_key"]),
        UniqueConstraint(columnNames = ["warehouse_code", "sku_code", "ledger_seq"]),
    ],
)
class InventoryCostLedger : BaseEntity() {

    @Column(name = "ledger_code", nullable = false, length = 64)
    var ledgerCode: String = ""

    @Column(name = "warehouse_code", nullable = false, length = 64)
    var warehouseCode: String = ""

    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Column(name = "ledger_seq", nullable = false)
    var ledgerSeq: Long = 0

    @Column(name = "period_key", nullable = false, length = 7)
    var periodKey: String = ""

    @Column(name = "idempotency_key", nullable = false, length = 128)
    var idempotencyKey: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 32)
    var entryType: CostLedgerEntryType = CostLedgerEntryType.PURCHASE_INBOUND

    @Column(name = "source_doc_type", nullable = false, length = 32)
    var sourceDocType: String = ""

    @Column(name = "source_doc_code", nullable = false, length = 128)
    var sourceDocCode: String = ""

    @Column(name = "reversal_of_ledger_id")
    var reversalOfLedgerId: Long? = null

    @Column(name = "effective_target_seq")
    var effectiveTargetSeq: Long? = null

    @Column(name = "batch_adjust_code", length = 64)
    var batchAdjustCode: String? = null

    @Column(name = "qty_delta", nullable = false)
    var qtyDelta: Int = 0

    @Column(name = "cost_delta_base", nullable = false, precision = 19, scale = 4)
    var costDeltaBase: BigDecimal = BigDecimal.ZERO

    @Column(name = "unit_cost_applied", nullable = false, precision = 19, scale = 6)
    var unitCostApplied: BigDecimal = BigDecimal.ZERO

    @Column(name = "currency_code", nullable = false, length = 16)
    var currencyCode: String = "CNY"

    @Column(name = "exchange_rate", nullable = false, precision = 19, scale = 6)
    var exchangeRate: BigDecimal = BigDecimal.ONE

    @Column(name = "original_amount", precision = 19, scale = 4)
    var originalAmount: BigDecimal? = null

    @Column(name = "occurred_at", nullable = false)
    var occurredAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "created_by", nullable = false, length = 64)
    var createdBy: String = "SYSTEM"
}
