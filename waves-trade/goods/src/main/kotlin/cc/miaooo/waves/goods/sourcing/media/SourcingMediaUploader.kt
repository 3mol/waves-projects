package cc.miaooo.waves.goods.sourcing.media

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.AuthPrincipal
import cc.miaooo.waves.common.security.PrincipalType
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.common.security.WavesAuthTokenCodec
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class UploadedMediaResult(
    val uploaderProvider: String,
    val assetCode: String,
    val accessPath: String,
    val contentType: String,
    val sizeBytes: Long,
)

/**
 * 采集图片上传统一 SPI（复用 `waves-base` 素材中心 + RustFS，常驻 Bean 禁止 `@ConditionalOnProperty`）。
 */
interface SourcingMediaUploader {
    val providerCode: String
    fun isAvailable(): Boolean
    fun unavailableReason(): String?
    fun upload(
        fileName: String,
        bytes: ByteArray,
        contentType: String,
        collectionTag: String,
    ): UploadedMediaResult
}

/**
 * 复用 `waves-base` 素材中心（`POST /api/base/assets/upload`），图片自动落盘至 `waves-dev`/`waves` 配置的 RustFS/S3。
 */
@Component
class BaseAssetMediaUploader(
    @Value("\${base.service.url:http://localhost:8084}")
    private val baseServiceUrl: String,
    private val authProperties: WavesAuthProperties?,
    @Value("\${spring.application.name:waves-trade}")
    private val serviceName: String = "waves-trade",
) : SourcingMediaUploader {

    @Autowired
    constructor(
        @Value("\${base.service.url:http://localhost:8084}") baseServiceUrl: String,
        authPropertiesProvider: ObjectProvider<WavesAuthProperties>,
        @Value("\${spring.application.name:waves-trade}") serviceName: String,
    ) : this(
        baseServiceUrl = baseServiceUrl,
        authProperties = authPropertiesProvider.ifAvailable,
        serviceName = serviceName,
    )

    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = RestClient.builder().build()
    private val objectMapper: ObjectMapper = jacksonObjectMapper()

    override val providerCode: String = CODE

    override fun isAvailable(): Boolean = unavailableReason() == null

    override fun unavailableReason(): String? = when {
        baseServiceUrl.isBlank() -> "未配置 base.service.url"
        else -> null
    }

    override fun upload(
        fileName: String,
        bytes: ByteArray,
        contentType: String,
        collectionTag: String,
    ): UploadedMediaResult {
        val reason = unavailableReason()
        if (reason != null) {
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, reason)
        }
        val url = "${baseServiceUrl.trim().trimEnd('/')}/api/base/assets/upload"
        val resource = object : ByteArrayResource(bytes) {
            override fun getFilename(): String = fileName
        }
        val form = LinkedMultiValueMap<String, Any>().apply {
            add("file", resource)
            add("bizScope", "GOODS")
            add("visibility", "PUBLIC")
            add("tags", collectionTag.take(512))
        }

        val raw = try {
            val req = restClient.post()
                .uri(url)
                .contentType(MediaType.MULTIPART_FORM_DATA)
            applyAuthHeader(req)
            req.body(form)
                .retrieve()
                .body(String::class.java)
                ?: throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "素材中心返回空响应")
        } catch (ex: BusinessException) {
            throw ex
        } catch (ex: RestClientResponseException) {
            log.warn("上传素材中心失败: status={}, body={}", ex.statusCode.value(), ex.responseBodyAsString.take(300))
            throw BusinessException(
                BusinessException.SOURCING_UPSTREAM_FAILED,
                "上传素材中心失败 (HTTP ${ex.statusCode.value()})",
                ex,
            )
        } catch (ex: Exception) {
            log.warn("上传素材中心异常: {}", ex.message)
            throw BusinessException(
                BusinessException.SOURCING_UPSTREAM_FAILED,
                "上传素材中心异常: ${ex.message ?: "网络错误"}",
                ex,
            )
        }

        val root = objectMapper.readTree(raw)
        val code = root.path("code").asInt(-1)
        if (code != 200) {
            val msg = root.path("message").asText("上传素材中心失败")
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "素材中心拒绝上传: $msg")
        }
        val data = root.path("data")
        val assetCode = data.path("assetCode").asText("")
        val accessPath = data.path("accessPath").asText("").ifBlank { data.path("accessUrl").asText("") }
        if (assetCode.isBlank() || accessPath.isBlank()) {
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "素材中心响应缺少 assetCode 或 accessPath")
        }
        return UploadedMediaResult(
            uploaderProvider = providerCode,
            assetCode = assetCode,
            accessPath = accessPath,
            contentType = data.path("contentType").asText(contentType),
            sizeBytes = data.path("sizeBytes").asLong(bytes.size.toLong()),
        )
    }

    private fun applyAuthHeader(req: RestClient.RequestBodySpec) {
        val rawHeader = AuthContextHolder.getRawHeader()
        if (!rawHeader.isNullOrBlank()) {
            req.header(AuthHeaders.HEADER_AUTH_CONTEXT, rawHeader)
            return
        }
        val props = authProperties ?: return
        val current = AuthContextHolder.get()
        if (current != null && current.type == PrincipalType.USER) {
            val signed = WavesAuthTokenCodec.sign(current, props.internalSecret, props.contextTtlSeconds)
            req.header(AuthHeaders.HEADER_AUTH_CONTEXT, signed)
            return
        }
        val internalToken = WavesAuthTokenCodec.sign(
            AuthPrincipal(
                type = PrincipalType.INTERNAL_SERVICE,
                serviceName = serviceName,
                actAsUser = current?.actAsUser,
            ),
            props.internalSecret,
            props.contextTtlSeconds,
        )
        req.header(AuthHeaders.HEADER_INTERNAL_TOKEN, internalToken)
    }

    companion object {
        const val CODE = "BASE_ASSET"
    }
}

/**
 * 零外部依赖内存上传器：供本地开发、Mock 采集与单元测试使用。
 */
@Component
class LocalMockMediaUploader : SourcingMediaUploader {

    private val stored = ConcurrentHashMap<String, UploadedMediaResult>()

    override val providerCode: String = CODE

    override fun isAvailable(): Boolean = true

    override fun unavailableReason(): String? = null

    override fun upload(
        fileName: String,
        bytes: ByteArray,
        contentType: String,
        collectionTag: String,
    ): UploadedMediaResult {
        val hash = sha256Hex(bytes).take(12).uppercase()
        val ext = fileName.substringAfterLast('.', "jpg").lowercase()
        val assetCode = "AST-MOCK-$hash"
        val res = UploadedMediaResult(
            uploaderProvider = providerCode,
            assetCode = assetCode,
            accessPath = "/mock-assets/$hash.$ext",
            contentType = contentType,
            sizeBytes = bytes.size.toLong(),
        )
        stored[assetCode] = res
        return res
    }

    companion object {
        const val CODE = "LOCAL_MOCK"

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
