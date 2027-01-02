package cc.miaooo.waves.goods.sourcing.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.math.BigDecimal
import java.time.LocalDateTime

@Entity
@Table(
    name = "sourcing_job",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_sourcing_job_code", columnNames = ["job_code"]),
    ],
)
class SourcingJob : BaseEntity() {

    @Column(name = "job_code", nullable = false, length = 64)
    var jobCode: String = ""

    @Column(name = "source_platform", nullable = false, length = 32)
    var sourcePlatform: String = "1688"

    @Column(name = "provider", nullable = false, length = 32)
    var provider: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_mode", nullable = false, length = 32)
    var triggerMode: SourcingTriggerMode = SourcingTriggerMode.OFFER_URLS

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: SourcingJobStatus = SourcingJobStatus.PENDING

    @Column(name = "external_run_id", length = 128)
    var externalRunId: String? = null

    @Column(name = "external_dataset_id", length = 128)
    var externalDatasetId: String? = null

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_payload_json", nullable = false, columnDefinition = "jsonb")
    var requestPayloadJson: String = "{}"

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_summary_json", nullable = false, columnDefinition = "jsonb")
    var resultSummaryJson: String = "{}"

    @Column(name = "total_requested", nullable = false)
    var totalRequested: Int = 0

    @Column(name = "succeeded_count", nullable = false)
    var succeededCount: Int = 0

    @Column(name = "failed_count", nullable = false)
    var failedCount: Int = 0

    @Column(name = "estimated_cost_usd", nullable = false, precision = 10, scale = 4)
    var estimatedCostUsd: BigDecimal = BigDecimal.ZERO

    @Column(name = "error_message", columnDefinition = "text")
    var errorMessage: String? = null

    @Column(name = "operator_name", length = 128)
    var operatorName: String? = null

    @Column(name = "started_at")
    var startedAt: LocalDateTime? = null

    @Column(name = "finished_at")
    var finishedAt: LocalDateTime? = null
}
