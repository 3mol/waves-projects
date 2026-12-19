package cc.miaooo.waves.inventory.service

import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import cc.miaooo.waves.inventory.repository.InventoryCostAuditLogRepository
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.MDC
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Audit Side：不可篡改审计日志服务（Append-Only + SHA-256 哈希链）。
 */
@Service
class InventoryCostAuditService(
    private val auditLogRepository: InventoryCostAuditLogRepository,
    private val objectMapper: ObjectMapper,
) {

    data class SnapshotState(
        val onHandQty: Int,
        val totalCostBase: BigDecimal,
        val movingAvgUnitCost: BigDecimal,
        val snapshotVersion: Long,
        val projectionEpoch: Long,
    )

    data class ChainVerificationResult(
        val warehouseCode: String,
        val skuCode: String,
        val valid: Boolean,
        val recordCount: Int,
        val brokenAtAuditCode: String? = null,
        val expectedPrevHash: String? = null,
        val actualPrevHash: String? = null,
        val expectedRecordHash: String? = null,
        val actualRecordHash: String? = null,
    )

    fun append(
        warehouseCode: String,
        skuCode: String,
        actionType: String,
        sourceDocType: String,
        sourceDocCode: String,
        before: SnapshotState,
        after: SnapshotState,
        deltaQty: Int,
        deltaCostBase: BigDecimal,
        varianceAmountBase: BigDecimal = InventoryWacCalculator.ZERO_AMOUNT,
        reasonCode: String,
        reasonDetail: String,
        ledgerId: Long? = null,
        adjustmentCode: String? = null,
        operatorIdOverride: String? = null,
        operatorNameOverride: String? = null,
    ): InventoryCostAuditLog {
        val prevHash = auditLogRepository.findLatestByWarehouseAndSku(warehouseCode, skuCode)?.recordHash
            ?: GENESIS_HASH
        val principal = AuthContextHolder.get()
        val operatorId = operatorIdOverride
            ?: principal?.userCode
            ?: principal?.username
            ?: "SYSTEM"
        val operatorName = operatorNameOverride ?: principal?.displayName ?: principal?.username
        val traceId = MDC.get("traceId")?.takeIf { it.isNotBlank() }

        val auditCode = "AUD-${UUID.randomUUID().toString().replace("-", "").take(16).uppercase()}"
        val beforeJson = objectMapper.writeValueAsString(before.normalized())
        val afterJson = objectMapper.writeValueAsString(after.normalized())
        val scaledDeltaCost = deltaCostBase.setScale(InventoryWacCalculator.AMOUNT_SCALE, RoundingMode.HALF_UP)
        val scaledVariance = varianceAmountBase.setScale(InventoryWacCalculator.AMOUNT_SCALE, RoundingMode.HALF_UP)
        val createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS)
        val recordHash = computeHash(
            prevHash = prevHash,
            auditCode = auditCode,
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            actionType = actionType,
            beforeSnapshotJson = beforeJson,
            afterSnapshotJson = afterJson,
            deltaQty = deltaQty,
            deltaCostBase = scaledDeltaCost,
            reasonCode = reasonCode,
            operatorId = operatorId,
            createdAt = createdAt,
        )

        val log = InventoryCostAuditLog().apply {
            this.auditCode = auditCode
            this.warehouseCode = warehouseCode
            this.skuCode = skuCode
            this.actionType = actionType
            this.adjustmentCode = adjustmentCode
            this.ledgerId = ledgerId
            this.sourceDocType = sourceDocType
            this.sourceDocCode = sourceDocCode
            this.beforeSnapshotJson = beforeJson
            this.afterSnapshotJson = afterJson
            this.deltaQty = deltaQty
            this.deltaCostBase = scaledDeltaCost
            this.varianceAmountBase = scaledVariance
            this.reasonCode = reasonCode
            this.reasonDetail = reasonDetail.take(500)
            this.operatorId = operatorId
            this.operatorName = operatorName
            this.traceId = traceId
            this.prevHash = prevHash
            this.recordHash = recordHash
            this.createdAt = createdAt
            this.updatedAt = createdAt
        }
        return auditLogRepository.save(log)
    }

    fun verifyChain(warehouseCode: String, skuCode: String): ChainVerificationResult {
        val records = auditLogRepository.findByWarehouseAndSkuOrderByIdAsc(warehouseCode, skuCode)
        var expectedPrev = GENESIS_HASH
        for (record in records) {
            if (record.prevHash != expectedPrev) {
                return ChainVerificationResult(
                    warehouseCode = warehouseCode,
                    skuCode = skuCode,
                    valid = false,
                    recordCount = records.size,
                    brokenAtAuditCode = record.auditCode,
                    expectedPrevHash = expectedPrev,
                    actualPrevHash = record.prevHash,
                )
            }
            val expectedHash = computeHash(
                prevHash = record.prevHash,
                auditCode = record.auditCode,
                warehouseCode = record.warehouseCode,
                skuCode = record.skuCode,
                actionType = record.actionType,
                beforeSnapshotJson = record.beforeSnapshotJson,
                afterSnapshotJson = record.afterSnapshotJson,
                deltaQty = record.deltaQty,
                deltaCostBase = record.deltaCostBase,
                reasonCode = record.reasonCode,
                operatorId = record.operatorId,
                createdAt = record.createdAt,
            )
            if (record.recordHash != expectedHash) {
                return ChainVerificationResult(
                    warehouseCode = warehouseCode,
                    skuCode = skuCode,
                    valid = false,
                    recordCount = records.size,
                    brokenAtAuditCode = record.auditCode,
                    expectedRecordHash = expectedHash,
                    actualRecordHash = record.recordHash,
                )
            }
            expectedPrev = record.recordHash
        }
        return ChainVerificationResult(
            warehouseCode = warehouseCode,
            skuCode = skuCode,
            valid = true,
            recordCount = records.size,
        )
    }

    private fun SnapshotState.normalized(): Map<String, Any> = linkedMapOf(
        "onHandQty" to onHandQty,
        "totalCostBase" to totalCostBase.setScale(InventoryWacCalculator.AMOUNT_SCALE, RoundingMode.HALF_UP).toPlainString(),
        "movingAvgUnitCost" to movingAvgUnitCost.setScale(InventoryWacCalculator.UNIT_COST_SCALE, RoundingMode.HALF_UP).toPlainString(),
        "snapshotVersion" to snapshotVersion,
        "projectionEpoch" to projectionEpoch,
    )

    companion object {
        const val GENESIS_HASH = "GENESIS"
        private val TS_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS")

        fun computeHash(
            prevHash: String,
            auditCode: String,
            warehouseCode: String,
            skuCode: String,
            actionType: String,
            beforeSnapshotJson: String,
            afterSnapshotJson: String,
            deltaQty: Int,
            deltaCostBase: BigDecimal,
            reasonCode: String,
            operatorId: String,
            createdAt: LocalDateTime,
        ): String {
            val scaledDelta = deltaCostBase.setScale(InventoryWacCalculator.AMOUNT_SCALE, RoundingMode.HALF_UP).toPlainString()
            val formattedTs = createdAt.truncatedTo(ChronoUnit.MICROS).format(TS_FORMATTER)
            val payload = listOf(
                prevHash,
                auditCode,
                warehouseCode,
                skuCode,
                actionType,
                beforeSnapshotJson,
                afterSnapshotJson,
                deltaQty.toString(),
                scaledDelta,
                reasonCode,
                operatorId,
                formattedTs,
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
