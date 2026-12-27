package cc.miaooo.waves.goods.publish.entity

import cc.miaooo.waves.common.entity.BaseEntity
import cc.miaooo.waves.common.enum.PublishAction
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
    name = "spu_publish_log",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_spu_publish_log_request_id", columnNames = ["publish_request_id"]),
    ],
)
class SpuPublishLog : BaseEntity() {

    @Column(name = "listing_id", nullable = false)
    var listingId: Long = 0L

    @Column(name = "publish_request_id", nullable = false, length = 128)
    var publishRequestId: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 32)
    var action: PublishAction = PublishAction.CREATE_OR_UPDATE

    @Column(name = "status", nullable = false, length = 32)
    var status: String = "PUBLISHING"

    @Column(name = "error_code", length = 64)
    var errorCode: String? = null

    @Column(name = "error_summary", columnDefinition = "text")
    var errorSummary: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "step_logs_json", nullable = false, columnDefinition = "jsonb")
    var stepLogsJson: String = "[]"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_snapshot_json", nullable = false, columnDefinition = "jsonb")
    var requestSnapshotJson: String = "{}"

    @Column(name = "operator_name", length = 128)
    var operatorName: String? = null

    @Column(name = "started_at", nullable = false)
    var startedAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "finished_at")
    var finishedAt: LocalDateTime? = null
}
