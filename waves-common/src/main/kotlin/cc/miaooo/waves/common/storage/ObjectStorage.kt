package cc.miaooo.waves.common.storage

import java.io.InputStream

/**
 * HTTP Range 字节区间（闭区间 `[start, endInclusive]`；[endInclusive] 为 null 表示直到文件末尾）。
 */
data class ByteRange(
    val start: Long,
    val endInclusive: Long? = null,
) {
    init {
        require(start >= 0L) { "range start must be >= 0" }
        require(endInclusive == null || endInclusive >= start) { "range endInclusive must be >= start" }
    }

    fun toHeaderValue(): String =
        if (endInclusive != null) "bytes=$start-$endInclusive" else "bytes=$start-"
}

data class StoredObjectMeta(
    val bucket: String,
    val key: String,
    val contentType: String?,
    val contentLength: Long,
    val eTag: String?,
)

class ObjectStream(
    val inputStream: InputStream,
    val contentType: String?,
    val contentLength: Long,
    val totalSize: Long,
    val rangeStart: Long,
    val rangeEndInclusive: Long,
    val partial: Boolean,
    val eTag: String?,
) : AutoCloseable {
    override fun close() {
        inputStream.close()
    }
}

data class PresignedUrl(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val expiresAtEpochSeconds: Long,
)

class StorageObjectNotFoundException(
    val bucket: String,
    val key: String,
) : RuntimeException("storage object not found: bucket=$bucket, key=$key")

class StorageOperationException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * 轻量对象存储统一端口，屏蔽本地目录与标准 S3（RustFS / R2 / OSS / COS / AWS S3）差异。
 */
interface ObjectStorage {
    fun providerName(): String

    fun ensureBucket(bucket: String)

    fun putObject(
        bucket: String,
        key: String,
        inputStream: InputStream,
        contentLength: Long,
        contentType: String,
    ): StoredObjectMeta

    fun getObject(
        bucket: String,
        key: String,
        range: ByteRange? = null,
    ): ObjectStream

    fun headObject(bucket: String, key: String): StoredObjectMeta?

    fun deleteObject(bucket: String, key: String)

    fun presignPut(
        bucket: String,
        key: String,
        contentType: String,
        expirySeconds: Long,
    ): PresignedUrl

    fun presignGet(
        bucket: String,
        key: String,
        expirySeconds: Long,
    ): PresignedUrl
}
