package cc.miaooo.waves.ordersync.document.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.document.DocumentProjectionStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime

@Entity
@Table(
    name = "external_order_document",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_ext_order_doc_shop_ext_id", columnNames = ["shop_code", "external_order_id"]),
    ],
)
class ExternalOrderDocument : BaseEntity() {

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Column(name = "adapter_name", nullable = false, length = 64)
    var adapterName: String = ""

    @Column(name = "external_order_id", nullable = false, length = 128)
    var externalOrderId: String = ""

    @Column(name = "external_created_at")
    var externalCreatedAt: LocalDateTime? = null

    @Column(name = "external_updated_at")
    var externalUpdatedAt: LocalDateTime? = null

    @Column(name = "status_hint", length = 64)
    var statusHint: String? = null

    @Column(name = "payment_status_hint", length = 64)
    var paymentStatusHint: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_payload", nullable = false, columnDefinition = "jsonb")
    var rawPayload: String = "{}"

    @Column(name = "payload_hash", nullable = false, length = 64)
    var payloadHash: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "projection_status", nullable = false, length = 32)
    var projectionStatus: DocumentProjectionStatus = DocumentProjectionStatus.RAW_SAVED

    @Column(name = "mapper_version", nullable = false)
    var mapperVersion: Int = 1

    @Column(name = "mapped_order_code", length = 128)
    var mappedOrderCode: String? = null

    @Column(name = "target_event_id", length = 128)
    var targetEventId: String? = null

    @Column(name = "replay_count", nullable = false)
    var replayCount: Int = 0

    @Column(name = "last_replayed_at")
    var lastReplayedAt: LocalDateTime? = null

    @Column(name = "last_error", columnDefinition = "TEXT")
    var lastError: String? = null

    @Column(name = "first_fetched_at", nullable = false)
    var firstFetchedAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "last_fetched_at", nullable = false)
    var lastFetchedAt: LocalDateTime = LocalDateTime.now()
}
