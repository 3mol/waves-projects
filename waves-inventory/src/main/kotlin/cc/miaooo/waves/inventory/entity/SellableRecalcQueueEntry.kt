package cc.miaooo.waves.inventory.entity

import cc.miaooo.waves.common.enum.ChannelRecalcTriggerReason
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.LocalDateTime

enum class RecalcQueueStatus {
    PENDING,
    DONE,
}

@Entity
@Table(name = "sellable_recalc_queue")
class SellableRecalcQueueEntry {

    @Id
    @Column(name = "sku_code", nullable = false, length = 64)
    var skuCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: RecalcQueueStatus = RecalcQueueStatus.PENDING

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 64)
    var reason: ChannelRecalcTriggerReason = ChannelRecalcTriggerReason.INVENTORY_CHANGED

    @Column(name = "reference_code", length = 128)
    var referenceCode: String? = null

    @Column(name = "force_report", nullable = false)
    var forceReport: Boolean = false

    @Column(name = "earliest_at", nullable = false)
    var earliestAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "due_at", nullable = false)
    var dueAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "version", nullable = false)
    var version: Long = 1L

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()
}
