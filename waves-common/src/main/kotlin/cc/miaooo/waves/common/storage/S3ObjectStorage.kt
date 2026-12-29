package cc.miaooo.waves.common.storage

import org.slf4j.LoggerFactory
import java.io.InputStream
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * 基于 JDK [HttpClient] 与 [AwsSigV4Signer] 的轻量 S3 兼容对象存储实现。
 *
 * 特点：
 * - 零第三方 SDK / Netty 依赖，GraalVM Native 镜像体积几乎零增长；
 * - 流式 `PUT`（`UNSIGNED-PAYLOAD` + `BodyPublishers.fromPublisher`），大视频不占堆内存；
 * - 支持 `pathStyleAccess`（RustFS/Garage/SeaweedFS/MinIO/R2）与 virtual-hosted-style（AWS S3/OSS/COS）；
 * - `presignPut` / `presignGet` 使用 `publicEndpoint`（若配置），保证浏览器直传签名 `Host` 一致。
 */
class S3ObjectStorage(
    private val properties: S3StorageProperties,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(properties.connectTimeoutSeconds.coerceAtLeast(1L)))
        .build(),
) : ObjectStorage {

    private val log = LoggerFactory.getLogger(javaClass)
    private val ensuredBuckets = ConcurrentHashMap.newKeySet<String>()

    override fun providerName(): String = "s3"

    override fun ensureBucket(bucket: String) {
        if (!properties.autoCreateBuckets || ensuredBuckets.contains(bucket)) {
            return
        }
        val uri = AwsSigV4Signer.buildBucketUri(properties.endpoint, bucket, properties.pathStyleAccess)
        val headReq = newSignedRequest("HEAD", uri, emptyMap(), HttpRequest.BodyPublishers.noBody())
        val headResp = send(headReq, HttpResponse.BodyHandlers.discarding(), "HEAD bucket $bucket")
        if (headResp.statusCode() in 200..299) {
            ensuredBuckets.add(bucket)
            return
        }
        if (headResp.statusCode() != 404) {
            log.warn("HEAD bucket {} returned HTTP {}; continuing without auto-create", bucket, headResp.statusCode())
            ensuredBuckets.add(bucket)
            return
        }
        val putReq = newSignedRequest("PUT", uri, emptyMap(), HttpRequest.BodyPublishers.noBody())
        val putResp = send(putReq, HttpResponse.BodyHandlers.ofString(), "PUT bucket $bucket")
        if (putResp.statusCode() in 200..299 || putResp.statusCode() == 409) {
            ensuredBuckets.add(bucket)
            log.info("S3 bucket ready: {}", bucket)
            return
        }
        throw StorageOperationException("failed to create S3 bucket '$bucket': HTTP ${putResp.statusCode()} ${putResp.body()}")
    }

    override fun putObject(
        bucket: String,
        key: String,
        inputStream: InputStream,
        contentLength: Long,
        contentType: String,
    ): StoredObjectMeta {
        ensureBucket(bucket)
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(properties.endpoint, bucket, cleanKey, properties.pathStyleAccess)
        val safeContentType = contentType.ifBlank { "application/octet-stream" }
        val publisher = when {
            contentLength == 0L -> HttpRequest.BodyPublishers.noBody()
            contentLength > 0L -> HttpRequest.BodyPublishers.fromPublisher(
                HttpRequest.BodyPublishers.ofInputStream { inputStream },
                contentLength,
            )
            else -> HttpRequest.BodyPublishers.ofInputStream { inputStream }
        }
        val request = newSignedRequest(
            method = "PUT",
            uri = uri,
            headers = mapOf("Content-Type" to safeContentType),
            bodyPublisher = publisher,
        )
        val response = send(request, HttpResponse.BodyHandlers.ofString(), "PUT object $bucket/$cleanKey")
        if (response.statusCode() !in 200..299) {
            throw StorageOperationException(
                "failed to put S3 object '$bucket/$cleanKey': HTTP ${response.statusCode()} ${response.body()}",
            )
        }
        return StoredObjectMeta(
            bucket = bucket,
            key = cleanKey,
            contentType = safeContentType,
            contentLength = if (contentLength >= 0L) contentLength else 0L,
            eTag = response.headers().firstValue("etag").orElse(null),
        )
    }

    override fun getObject(bucket: String, key: String, range: ByteRange?): ObjectStream {
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(properties.endpoint, bucket, cleanKey, properties.pathStyleAccess)
        val headers = if (range != null) {
            mapOf("Range" to range.toHeaderValue())
        } else {
            emptyMap()
        }
        val request = newSignedRequest("GET", uri, headers, HttpRequest.BodyPublishers.noBody())
        val response = send(request, HttpResponse.BodyHandlers.ofInputStream(), "GET object $bucket/$cleanKey")
        val status = response.statusCode()
        if (status == 404) {
            runCatching { response.body().close() }
            throw StorageObjectNotFoundException(bucket, cleanKey)
        }
        if (status != 200 && status != 206) {
            val detail = runCatching { response.body().bufferedReader().readText() }.getOrDefault("")
            throw StorageOperationException("failed to get S3 object '$bucket/$cleanKey': HTTP $status $detail")
        }

        val contentType = response.headers().firstValue("content-type").orElse(null)
        val eTag = response.headers().firstValue("etag").orElse(null)
        val contentLength = response.headers().firstValueAsLong("content-length").orElse(0L)
        val contentRange = response.headers().firstValue("content-range").orElse(null)
        val parsedRange = parseContentRange(contentRange)

        return if (status == 206 && parsedRange != null) {
            ObjectStream(
                inputStream = response.body(),
                contentType = contentType,
                contentLength = contentLength,
                totalSize = parsedRange.total,
                rangeStart = parsedRange.start,
                rangeEndInclusive = parsedRange.end,
                partial = true,
                eTag = eTag,
            )
        } else {
            ObjectStream(
                inputStream = response.body(),
                contentType = contentType,
                contentLength = contentLength,
                totalSize = contentLength,
                rangeStart = 0L,
                rangeEndInclusive = if (contentLength == 0L) 0L else contentLength - 1L,
                partial = false,
                eTag = eTag,
            )
        }
    }

    override fun headObject(bucket: String, key: String): StoredObjectMeta? {
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(properties.endpoint, bucket, cleanKey, properties.pathStyleAccess)
        val request = newSignedRequest("HEAD", uri, emptyMap(), HttpRequest.BodyPublishers.noBody())
        val response = send(request, HttpResponse.BodyHandlers.discarding(), "HEAD object $bucket/$cleanKey")
        return when (response.statusCode()) {
            404 -> null
            in 200..299 -> StoredObjectMeta(
                bucket = bucket,
                key = cleanKey,
                contentType = response.headers().firstValue("content-type").orElse(null),
                contentLength = response.headers().firstValueAsLong("content-length").orElse(0L),
                eTag = response.headers().firstValue("etag").orElse(null),
            )
            else -> throw StorageOperationException("failed to head S3 object '$bucket/$cleanKey': HTTP ${response.statusCode()}")
        }
    }

    override fun deleteObject(bucket: String, key: String) {
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(properties.endpoint, bucket, cleanKey, properties.pathStyleAccess)
        val request = newSignedRequest("DELETE", uri, emptyMap(), HttpRequest.BodyPublishers.noBody())
        val response = send(request, HttpResponse.BodyHandlers.ofString(), "DELETE object $bucket/$cleanKey")
        if (response.statusCode() !in 200..299 && response.statusCode() != 404) {
            throw StorageOperationException(
                "failed to delete S3 object '$bucket/$cleanKey': HTTP ${response.statusCode()} ${response.body()}",
            )
        }
    }

    override fun presignPut(
        bucket: String,
        key: String,
        contentType: String,
        expirySeconds: Long,
    ): PresignedUrl {
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(
            endpoint = properties.effectivePublicEndpoint(),
            bucket = bucket,
            key = cleanKey,
            pathStyleAccess = properties.pathStyleAccess,
        )
        val safeContentType = contentType.ifBlank { "application/octet-stream" }
        return AwsSigV4Signer.presignUrl(
            method = "PUT",
            uri = uri,
            accessKey = properties.accessKey,
            secretKey = properties.secretKey,
            region = properties.region,
            expirySeconds = expirySeconds,
            extraSignedHeaders = mapOf("Content-Type" to safeContentType),
        )
    }

    override fun presignGet(bucket: String, key: String, expirySeconds: Long): PresignedUrl {
        val cleanKey = key.trimStart('/')
        val uri = AwsSigV4Signer.buildObjectUri(
            endpoint = properties.effectivePublicEndpoint(),
            bucket = bucket,
            key = cleanKey,
            pathStyleAccess = properties.pathStyleAccess,
        )
        return AwsSigV4Signer.presignUrl(
            method = "GET",
            uri = uri,
            accessKey = properties.accessKey,
            secretKey = properties.secretKey,
            region = properties.region,
            expirySeconds = expirySeconds,
        )
    }

    private fun newSignedRequest(
        method: String,
        uri: java.net.URI,
        headers: Map<String, String>,
        bodyPublisher: HttpRequest.BodyPublisher,
    ): HttpRequest {
        val signedHeaders = AwsSigV4Signer.signHeaders(
            method = method,
            uri = uri,
            headers = headers,
            payloadHash = AwsSigV4Signer.UNSIGNED_PAYLOAD,
            accessKey = properties.accessKey,
            secretKey = properties.secretKey,
            region = properties.region,
        )
        val builder = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(properties.requestTimeoutSeconds.coerceAtLeast(1L)))
            .method(method, bodyPublisher)
        headers.forEach { (k, v) -> builder.header(k, v) }
        signedHeaders.forEach { (k, v) -> builder.header(k, v) }
        return builder.build()
    }

    private fun <T> send(
        request: HttpRequest,
        handler: HttpResponse.BodyHandler<T>,
        action: String,
    ): HttpResponse<T> = try {
        httpClient.send(request, handler)
    } catch (ex: Exception) {
        if (ex is InterruptedException) {
            Thread.currentThread().interrupt()
        }
        throw StorageOperationException("S3 request failed ($action): ${ex.message}", ex)
    }

    private data class ParsedContentRange(val start: Long, val end: Long, val total: Long)

    private fun parseContentRange(header: String?): ParsedContentRange? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        return ParsedContentRange(start, end, total)
    }

    private companion object {
        val CONTENT_RANGE_REGEX = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+)$", RegexOption.IGNORE_CASE)
    }
}
