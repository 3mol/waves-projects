package cc.miaooo.waves.common.storage

import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.TreeMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 纯 JDK AWS Signature Version 4（`AWS4-HMAC-SHA256`）签名器。
 *
 * 兼容 RustFS / Garage / SeaweedFS / MinIO / Cloudflare R2 / AWS S3 / 阿里云 OSS / 腾讯云 COS。
 * 零第三方依赖，GraalVM Native 友好。
 */
object AwsSigV4Signer {

    const val SERVICE = "s3"
    const val ALGORITHM = "AWS4-HMAC-SHA256"
    const val UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD"

    private val AMZ_DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    private val DATE_STAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC)

    fun buildBucketUri(endpoint: String, bucket: String, pathStyleAccess: Boolean): URI {
        val base = parseEndpoint(endpoint)
        val basePath = base.rawPath.orEmpty().trimEnd('/')
        val host = if (pathStyleAccess) {
            hostWithOptionalPort(base)
        } else {
            val portPart = if (isDefaultPort(base)) "" else ":${base.port}"
            "$bucket.${base.host}$portPart"
        }
        val path = if (pathStyleAccess) {
            "$basePath/${encodeComponent(bucket)}"
        } else {
            basePath.ifEmpty { "/" }
        }
        return URI.create("${base.scheme}://$host$path")
    }

    fun buildObjectUri(endpoint: String, bucket: String, key: String, pathStyleAccess: Boolean): URI {
        val base = parseEndpoint(endpoint)
        val basePath = base.rawPath.orEmpty().trimEnd('/')
        val encodedKey = encodePath(key.trimStart('/'))
        val host = if (pathStyleAccess) {
            hostWithOptionalPort(base)
        } else {
            val portPart = if (isDefaultPort(base)) "" else ":${base.port}"
            "$bucket.${base.host}$portPart"
        }
        val path = if (pathStyleAccess) {
            "$basePath/${encodeComponent(bucket)}/$encodedKey"
        } else {
            "$basePath/$encodedKey"
        }
        return URI.create("${base.scheme}://$host$path")
    }

    fun hostHeaderValue(uri: URI): String = hostWithOptionalPort(uri)

    /**
     * 生成 Header 签名头。
     *
     * 返回值包含 `x-amz-date`、`x-amz-content-sha256` 与 `Authorization`；
     * 刻意**不包含** `host`，因为 JDK `java.net.http.HttpClient` 禁止手动设置受限头 `Host`，
     * 但 `host` 会正常参与规范请求与签名的计算。
     */
    fun signHeaders(
        method: String,
        uri: URI,
        headers: Map<String, String> = emptyMap(),
        payloadHash: String = UNSIGNED_PAYLOAD,
        accessKey: String,
        secretKey: String,
        region: String,
        instant: Instant = Instant.now(),
    ): Map<String, String> {
        val amzDate = AMZ_DATE_FORMAT.format(instant)
        val dateStamp = DATE_STAMP_FORMAT.format(instant)
        val host = hostHeaderValue(uri)

        val canonicalHeadersMap = TreeMap<String, String>()
        headers.forEach { (k, v) ->
            val lower = k.trim().lowercase()
            if (lower.isNotEmpty() && lower != "authorization") {
                canonicalHeadersMap[lower] = v.trim().replace(Regex("\\s+"), " ")
            }
        }
        canonicalHeadersMap["host"] = host
        canonicalHeadersMap["x-amz-content-sha256"] = payloadHash
        canonicalHeadersMap["x-amz-date"] = amzDate

        val canonicalHeaders = canonicalHeadersMap.entries.joinToString("\n", postfix = "\n") {
            "${it.key}:${it.value}"
        }
        val signedHeaders = canonicalHeadersMap.keys.joinToString(";")
        val canonicalUri = normalizedCanonicalUri(uri)
        val canonicalQuery = canonicalQueryString(uri.rawQuery)

        val canonicalRequest = listOf(
            method.uppercase(),
            canonicalUri,
            canonicalQuery,
            canonicalHeaders,
            signedHeaders,
            payloadHash,
        ).joinToString("\n")

        val credentialScope = "$dateStamp/$region/$SERVICE/aws4_request"
        val stringToSign = listOf(
            ALGORITHM,
            amzDate,
            credentialScope,
            sha256Hex(canonicalRequest),
        ).joinToString("\n")

        val signingKey = deriveSigningKey(secretKey, dateStamp, region, SERVICE)
        val signature = hmacSha256Hex(signingKey, stringToSign)
        val authorization = "$ALGORITHM Credential=$accessKey/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"

        return linkedMapOf(
            "x-amz-date" to amzDate,
            "x-amz-content-sha256" to payloadHash,
            "Authorization" to authorization,
        )
    }

    /**
     * 生成 Query String 预签名 URL（`X-Amz-Algorithm` / `X-Amz-Signature`）。
     */
    fun presignUrl(
        method: String,
        uri: URI,
        accessKey: String,
        secretKey: String,
        region: String,
        expirySeconds: Long,
        instant: Instant = Instant.now(),
        extraSignedHeaders: Map<String, String> = emptyMap(),
    ): PresignedUrl {
        val safeExpiry = expirySeconds.coerceIn(1L, 604_800L)
        val amzDate = AMZ_DATE_FORMAT.format(instant)
        val dateStamp = DATE_STAMP_FORMAT.format(instant)
        val credentialScope = "$dateStamp/$region/$SERVICE/aws4_request"
        val credential = "$accessKey/$credentialScope"

        val canonicalHeadersMap = TreeMap<String, String>()
        extraSignedHeaders.forEach { (k, v) ->
            val lower = k.trim().lowercase()
            if (lower.isNotEmpty()) {
                canonicalHeadersMap[lower] = v.trim().replace(Regex("\\s+"), " ")
            }
        }
        canonicalHeadersMap["host"] = hostHeaderValue(uri)

        val canonicalHeaders = canonicalHeadersMap.entries.joinToString("\n", postfix = "\n") {
            "${it.key}:${it.value}"
        }
        val signedHeaders = canonicalHeadersMap.keys.joinToString(";")

        val queryParams = TreeMap<String, String>()
        uri.rawQuery?.takeIf { it.isNotEmpty() }?.split('&')?.forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx >= 0) {
                queryParams[pair.substring(0, idx)] = pair.substring(idx + 1)
            } else if (pair.isNotEmpty()) {
                queryParams[pair] = ""
            }
        }
        queryParams[encodeComponent("X-Amz-Algorithm")] = encodeComponent(ALGORITHM)
        queryParams[encodeComponent("X-Amz-Credential")] = encodeComponent(credential)
        queryParams[encodeComponent("X-Amz-Date")] = encodeComponent(amzDate)
        queryParams[encodeComponent("X-Amz-Expires")] = encodeComponent(safeExpiry.toString())
        queryParams[encodeComponent("X-Amz-SignedHeaders")] = encodeComponent(signedHeaders)

        val canonicalQuery = queryParams.entries.joinToString("&") { "${it.key}=${it.value}" }
        val canonicalUri = normalizedCanonicalUri(uri)

        val canonicalRequest = listOf(
            method.uppercase(),
            canonicalUri,
            canonicalQuery,
            canonicalHeaders,
            signedHeaders,
            UNSIGNED_PAYLOAD,
        ).joinToString("\n")

        val stringToSign = listOf(
            ALGORITHM,
            amzDate,
            credentialScope,
            sha256Hex(canonicalRequest),
        ).joinToString("\n")

        val signingKey = deriveSigningKey(secretKey, dateStamp, region, SERVICE)
        val signature = hmacSha256Hex(signingKey, stringToSign)

        val baseUri = "${uri.scheme}://${hostHeaderValue(uri)}$canonicalUri"
        val finalUrl = "$baseUri?$canonicalQuery&X-Amz-Signature=$signature"

        return PresignedUrl(
            url = finalUrl,
            method = method.uppercase(),
            headers = extraSignedHeaders.toMap(),
            expiresAtEpochSeconds = instant.epochSecond + safeExpiry,
        )
    }

    /**
     * AWS SigV4 RFC3986 路径编码：保留 `/` 分隔符，空格编码为 `%20`，`~` 不编码。
     */
    fun encodePath(path: String): String =
        path.split('/').joinToString("/") { encodeComponent(it) }

    /**
     * AWS SigV4 RFC3986 单段编码。
     */
    fun encodeComponent(value: String): String {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            val ch = b.toChar()
            val unreserved = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == '-' || ch == '_' || ch == '.' || ch == '~'
            if (unreserved) {
                sb.append(ch)
            } else {
                sb.append('%')
                sb.append(HEX_UPPER[b ushr 4])
                sb.append(HEX_UPPER[b and 0x0F])
            }
        }
        return sb.toString()
    }

    fun sha256Hex(input: String): String = sha256Hex(input.toByteArray(StandardCharsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return toHex(digest)
    }

    private fun deriveSigningKey(secretKey: String, dateStamp: String, region: String, service: String): ByteArray {
        val kSecret = "AWS4$secretKey".toByteArray(StandardCharsets.UTF_8)
        val kDate = hmacSha256(kSecret, dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, service)
        return hmacSha256(kService, "aws4_request")
    }

    private fun hmacSha256Hex(key: ByteArray, data: String): String =
        toHex(hmacSha256(key, data))

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    }

    private fun normalizedCanonicalUri(uri: URI): String {
        val rawPath = uri.rawPath.orEmpty()
        return if (rawPath.isEmpty()) "/" else rawPath
    }

    private fun canonicalQueryString(rawQuery: String?): String {
        if (rawQuery.isNullOrEmpty()) return ""
        return rawQuery.split('&')
            .filter { it.isNotEmpty() }
            .map { pair ->
                val idx = pair.indexOf('=')
                if (idx >= 0) pair.substring(0, idx) to pair.substring(idx + 1)
                else pair to ""
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { "${it.first}=${it.second}" }
    }

    private fun parseEndpoint(endpoint: String): URI {
        val trimmed = endpoint.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "s3 endpoint must not be blank" }
        val uri = URI.create(trimmed)
        require(uri.scheme == "http" || uri.scheme == "https") { "s3 endpoint must use http or https: $endpoint" }
        require(!uri.host.isNullOrBlank()) { "s3 endpoint host must not be blank: $endpoint" }
        return uri
    }

    private fun hostWithOptionalPort(uri: URI): String =
        if (isDefaultPort(uri)) uri.host else "${uri.host}:${uri.port}"

    private fun isDefaultPort(uri: URI): Boolean =
        uri.port == -1 || (uri.scheme == "http" && uri.port == 80) || (uri.scheme == "https" && uri.port == 443)

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_LOWER[v ushr 4]
            chars[i * 2 + 1] = HEX_LOWER[v and 0x0F]
        }
        return String(chars)
    }

    private val HEX_LOWER = "0123456789abcdef".toCharArray()
    private val HEX_UPPER = "0123456789ABCDEF".toCharArray()
}
