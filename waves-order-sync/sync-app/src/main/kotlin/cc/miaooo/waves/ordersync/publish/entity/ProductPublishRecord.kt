package cc.miaooo.waves.ordersync.publish.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PublishAction
import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.publish.ProductPublishRecordStatus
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
    name = "product_publish_record",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_product_publish_req_id", columnNames = ["publish_request_id"]),
    ],
)
class ProductPublishRecord : BaseEntity() {

    @Column(name = "publish_request_id", nullable = false, length = 128)
    var publishRequestId: String = ""

    @Column(name = "listing_id", nullable = false)
    var listingId: Long = 0L

    @Column(name = "spu_code", nullable = false, length = 128)
    var spuCode: String = ""

    @Column(name = "shop_code", nullable = false, length = 64)
    var shopCode: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "sales_platform", nullable = false, length = 32)
    var salesPlatform: SalesPlatform = SalesPlatform.INDEPENDENT

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 32)
    var action: PublishAction = PublishAction.CREATE_OR_UPDATE

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: ProductPublishRecordStatus = ProductPublishRecordStatus.FAILED

    @Column(name = "adapter_name", nullable = false, length = 64)
    var adapterName: String = ""

    @Column(name = "external_product_id", length = 128)
    var externalProductId: String? = null

    @Column(name = "error_code", length = 64)
    var errorCode: String? = null

    @Column(name = "last_error", columnDefinition = "TEXT")
    var lastError: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "step_logs_json", nullable = false, columnDefinition = "jsonb")
    var stepLogsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_snapshot_json", nullable = false, columnDefinition = "jsonb")
    var requestSnapshotJson: String = "{}"

    @Column(name = "retry_count", nullable = false)
    var retryCount: Int = 0

    @Column(name = "last_attempted_at")
    var lastAttemptedAt: LocalDateTime? = null
}
