package cc.miaooo.waves.goods.sourcing.media

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

data class FetchedImage(
    val bytes: ByteArray,
    val contentType: String,
    val extension: String,
)

interface RemoteImageFetcher {
    fun fetch(url: String): FetchedImage
}

/**
 * 带 SSRF 防护、Content-Type 白名单、大小上限熔断与超时的远程图片拉取器。
 */
@Component
class HttpRemoteImageFetcher(
    private val sourcingProperties: SourcingProperties,
    private val hostValidator: (URI) -> Unit = ::validatePublicHttpUri,
) : RemoteImageFetcher {

    @Autowired
    constructor(sourcingProperties: SourcingProperties) : this(
        sourcingProperties = sourcingProperties,
        hostValidator = ::validatePublicHttpUri,
    )

    private val httpClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(sourcingProperties.media.connectTimeoutMs.toLong().coerceAtLeast(1000L)))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    override fun fetch(url: String): FetchedImage {
        var currentUri = parseAndValidate(url)
        var redirects = 0
        while (true) {
            val request = HttpRequest.newBuilder(currentUri)
                .GET()
                .timeout(Duration.ofMillis(sourcingProperties.media.readTimeoutMs.toLong().coerceAtLeast(1000L)))
                .header("User-Agent", "Mozilla/5.0 (compatible; WavesSourcingIngest/1.0)")
                .header("Accept", "image/webp,image/png,image/jpeg,image/gif,*/*;q=0.5")
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
            val status = response.statusCode()
            if (status in 300..399) {
                response.body().close()
                val location = response.headers().firstValue("location").orElse("")
                if (location.isBlank() || redirects >= MAX_REDIRECTS) {
                    throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "图片重定向异常 (HTTP $status)")
                }
                currentUri = parseAndValidate(currentUri.resolve(location).toString())
                redirects++
                continue
            }
            if (status !in 200..299) {
                response.body().close()
                throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "下载图片失败 (HTTP $status)")
            }

            val rawContentType = response.headers().firstValue("content-type").orElse("")
                .substringBefore(';')
                .trim()
                .lowercase()
            val extension = ALLOWED_CONTENT_TYPES[rawContentType]
                ?: run {
                    response.body().close()
                    throw BusinessException(
                        BusinessException.SOURCING_UPSTREAM_FAILED,
                        "不支持的图片类型: ${rawContentType.ifEmpty { "unknown" }}",
                    )
                }

            val maxBytes = sourcingProperties.media.maxFileSizeMb.toLong().coerceAtLeast(1L) * 1024L * 1024L
            val contentLength = response.headers().firstValueAsLong("content-length").orElse(-1L)
            if (contentLength > maxBytes) {
                response.body().close()
                throw BusinessException(
                    BusinessException.SOURCING_UPSTREAM_FAILED,
                    "图片大小超出上限 (${sourcingProperties.media.maxFileSizeMb} MB)",
                )
            }

            val bytes = response.body().use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) {
                        throw BusinessException(
                            BusinessException.SOURCING_UPSTREAM_FAILED,
                            "图片大小超出上限 (${sourcingProperties.media.maxFileSizeMb} MB)",
                        )
                    }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) {
                throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "下载到的图片内容为空")
            }
            return FetchedImage(bytes = bytes, contentType = rawContentType, extension = extension)
        }
    }

    private fun parseAndValidate(rawUrl: String): URI {
        val trimmed = rawUrl.trim()
        val uri = try {
            URI.create(trimmed)
        } catch (ex: Exception) {
            throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "无效图片链接: $trimmed", ex)
        }
        hostValidator(uri)
        return uri
    }

    companion object {
        private const val MAX_REDIRECTS = 3

        val ALLOWED_CONTENT_TYPES: Map<String, String> = mapOf(
            "image/jpeg" to "jpg",
            "image/jpg" to "jpg",
            "image/png" to "png",
            "image/webp" to "webp",
            "image/gif" to "gif",
        )

        fun validatePublicHttpUri(uri: URI) {
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "仅允许 http/https 图片协议")
            }
            val host = uri.host
                ?: throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "图片链接缺少主机名")
            val addresses = try {
                InetAddress.getAllByName(host)
            } catch (ex: Exception) {
                throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "无法解析图片域名: $host", ex)
            }
            if (addresses.isEmpty()) {
                throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "图片域名无可用地址: $host")
            }
            for (addr in addresses) {
                if (addr.isLoopbackAddress ||
                    addr.isAnyLocalAddress ||
                    addr.isSiteLocalAddress ||
                    addr.isLinkLocalAddress ||
                    addr.isMulticastAddress
                ) {
                    throw BusinessException(BusinessException.SOURCING_UPSTREAM_FAILED, "拒绝访问内网或保留地址: $host")
                }
            }
        }
    }
}
