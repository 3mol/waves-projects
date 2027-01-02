package cc.miaooo.waves.goods.sourcing.provider

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.math.BigDecimal

/**
 * Apify `scrapewise/alibaba-1688-scraper` 适配器（仅支持 `offerUrls` 精采模式）。
 * Token 仅通过 HTTP `Authorization: Bearer` 请求头传递，严禁写入 URL 或日志。
 */
@Component
class Apify1688SourcingProvider(
    private val sourcingProperties: SourcingProperties,
) : SourcingProvider {

    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = RestClient.builder().build()
    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    override val providerCode: String = CODE

    override fun isAvailable(): Boolean = unavailableReason() == null

    override fun unavailableReason(): String? = when {
        sourcingProperties.apify.token.isBlank() -> "未配置 WAVES_SOURCING_APIFY_TOKEN"
        sourcingProperties.apify.actorId.isBlank() -> "未配置 WAVES_SOURCING_APIFY_ACTOR_ID"
        else -> null
    }

    override fun submitOfferUrlsJob(
        offerUrls: List<String>,
        translateTo: String?,
        maxChargeUsd: BigDecimal,
    ): SubmittedRun {
        ensureAvailable()
        val baseUrl = sourcingProperties.apify.baseUrl.trim().trimEnd('/')
        val actorId = sourcingProperties.apify.actorId.trim()
        val url = "$baseUrl/v2/acts/$actorId/runs?maxTotalChargeUsd=${maxChargeUsd.stripTrailingZeros().toPlainString()}"

        val body = linkedMapOf<String, Any>(
            "offerUrls" to offerUrls,
            "includeDetails" to true,
            "includeSkuDetails" to true,
        )
        if (!translateTo.isNullOrBlank()) {
            body["translateTo"] = translateTo.trim()
        }

        val root = executeRequest("启动 Apify Run") {
            restClient.post()
                .uri(url)
                .header("Authorization", "Bearer ${sourcingProperties.apify.token.trim()}")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String::class.java)
        }
        val data = root.path("data")
        val runId = data.path("id").asText("").trim()
        val datasetId = data.path("defaultDatasetId").asText("").trim()
        val status = data.path("status").asText("RUNNING").uppercase()
        if (runId.isEmpty()) {
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "Apify 未返回 runId")
        }
        return SubmittedRun(
            externalRunId = runId,
            externalDatasetId = datasetId,
            initialStatus = status,
            immediateTerminal = false,
        )
    }

    override fun pollJobStatus(externalRunId: String): RunStatusResult {
        ensureAvailable()
        val baseUrl = sourcingProperties.apify.baseUrl.trim().trimEnd('/')
        val url = "$baseUrl/v2/actor-runs/${externalRunId.trim()}"
        val root = executeRequest("查询 Apify Run 状态") {
            restClient.get()
                .uri(url)
                .header("Authorization", "Bearer ${sourcingProperties.apify.token.trim()}")
                .retrieve()
                .body(String::class.java)
        }
        val data = root.path("data")
        val status = data.path("status").asText("FAILED").uppercase()
        val datasetId = data.path("defaultDatasetId").asText("").takeIf { it.isNotBlank() }
        val usageUsd = data.path("usageTotalUsd").takeIf { it.isNumber }?.decimalValue()
        val statusMessage = data.path("statusMessage").asText("").takeIf { it.isNotBlank() }
        return RunStatusResult(
            status = status,
            externalDatasetId = datasetId,
            usageTotalUsd = usageUsd,
            errorMessage = if (status in setOf("FAILED", "ABORTED", "TIMED-OUT")) statusMessage ?: "Apify 运行终止: $status" else null,
        )
    }

    override fun fetchDatasetItems(externalDatasetId: String): List<JsonNode> {
        ensureAvailable()
        val baseUrl = sourcingProperties.apify.baseUrl.trim().trimEnd('/')
        val url = "$baseUrl/v2/datasets/${externalDatasetId.trim()}/items?clean=true&format=json"
        val root = executeRequest("拉取 Apify Dataset") {
            restClient.get()
                .uri(url)
                .header("Authorization", "Bearer ${sourcingProperties.apify.token.trim()}")
                .retrieve()
                .body(String::class.java)
        }
        return if (root.isArray) root.toList() else emptyList()
    }

    private fun executeRequest(action: String, block: () -> String?): JsonNode {
        val raw = try {
            block() ?: throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "$action 返回空响应")
        } catch (ex: BusinessException) {
            throw ex
        } catch (ex: RestClientResponseException) {
            log.warn("{}失败: status={}, body={}", action, ex.statusCode.value(), ex.responseBodyAsString.take(300))
            throw BusinessException(
                BusinessException.SOURCING_UPSTREAM_FAILED,
                "$action 失败 (HTTP ${ex.statusCode.value()})",
                ex,
            )
        } catch (ex: Exception) {
            log.warn("{}异常: {}", action, ex.message)
            throw BusinessException(
                BusinessException.SOURCING_UPSTREAM_FAILED,
                "$action 异常: ${ex.message ?: "网络或解析错误"}",
                ex,
            )
        }
        return try {
            objectMapper.readTree(raw)
        } catch (ex: Exception) {
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "$action 响应非合法 JSON", ex)
        }
    }

    private fun ensureAvailable() {
        val reason = unavailableReason()
        if (reason != null) {
            throw BusinessException(BusinessException.SOURCING_PROVIDER_UNAVAILABLE, reason)
        }
    }

    companion object {
        const val CODE = "APIFY_1688"
    }
}
