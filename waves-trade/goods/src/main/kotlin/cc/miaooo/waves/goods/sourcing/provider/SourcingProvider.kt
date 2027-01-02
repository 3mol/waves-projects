package cc.miaooo.waves.goods.sourcing.provider

import com.fasterxml.jackson.databind.JsonNode
import java.math.BigDecimal

data class SubmittedRun(
    val externalRunId: String,
    val externalDatasetId: String,
    val initialStatus: String,
    val immediateTerminal: Boolean = false,
)

data class RunStatusResult(
    val status: String,
    val externalDatasetId: String?,
    val usageTotalUsd: BigDecimal? = null,
    val errorMessage: String? = null,
) {
    val isTerminal: Boolean
        get() = status in TERMINAL_STATUSES

    val isSucceeded: Boolean
        get() = status == "SUCCEEDED"

    companion object {
        val TERMINAL_STATUSES = setOf("SUCCEEDED", "FAILED", "ABORTED", "TIMED-OUT")
    }
}

/**
 * 货源采集通道 SPI（常驻注册 Bean，禁止 `@ConditionalOnProperty` 在 Native AOT 构建期固化）。
 */
interface SourcingProvider {
    val providerCode: String
    fun isAvailable(): Boolean
    fun unavailableReason(): String?
    fun submitOfferUrlsJob(offerUrls: List<String>, translateTo: String?, maxChargeUsd: BigDecimal): SubmittedRun
    fun pollJobStatus(externalRunId: String): RunStatusResult
    fun fetchDatasetItems(externalDatasetId: String): List<JsonNode>
}
