package cc.miaooo.waves.task.storage

import cc.miaooo.waves.common.storage.ObjectStorage
import cc.miaooo.waves.common.storage.StorageObjectNotFoundException
import cc.miaooo.waves.common.storage.WavesStorageProperties
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI

/**
 * 基于统一 [ObjectStorage] 的 S3 对象存储实现（兼容 RustFS / R2 / OSS / COS / AWS S3）。
 *
 * 任务导入导出文件统一存放于私有桶 `private/task/` 前缀下；返回 URL 格式为
 * `s3://{bucket}/{objectKey}`，可直接喂回 [download] / [delete]。
 */
class S3TaskStorage(
    private val objectStorage: ObjectStorage,
    private val storageProperties: WavesStorageProperties,
    private val keyPrefix: String = DEFAULT_PREFIX,
) : TaskStorage {

    override fun upload(inputStream: InputStream, key: String): String {
        val bucket = storageProperties.s3.privateBucket
        val objectKey = toObjectKey(key)
        val bytes = inputStream.use { it.readAllBytes() }
        val contentType = guessContentType(objectKey)
        objectStorage.putObject(
            bucket = bucket,
            key = objectKey,
            inputStream = ByteArrayInputStream(bytes),
            contentLength = bytes.size.toLong(),
            contentType = contentType,
        )
        return "s3://$bucket/$objectKey"
    }

    override fun download(url: String): InputStream {
        val (bucket, objectKey) = parseLocation(url)
        return try {
            objectStorage.getObject(bucket, objectKey).inputStream
        } catch (_: StorageObjectNotFoundException) {
            throw FileNotFoundException(url, "s3://$bucket/$objectKey")
        }
    }

    override fun delete(url: String) {
        val (bucket, objectKey) = parseLocation(url)
        objectStorage.deleteObject(bucket, objectKey)
    }

    private fun toObjectKey(key: String): String {
        val cleanKey = key.trim().trimStart('/')
        val cleanPrefix = keyPrefix.trim().trim('/')
        return if (cleanPrefix.isEmpty()) cleanKey else "$cleanPrefix/$cleanKey"
    }

    private fun parseLocation(url: String): Pair<String, String> {
        val trimmed = url.trim()
        if (trimmed.startsWith("s3://", ignoreCase = true)) {
            val uri = URI.create(trimmed)
            val bucket = uri.host?.takeIf { it.isNotBlank() } ?: storageProperties.s3.privateBucket
            val key = uri.path.trimStart('/')
            return bucket to key
        }
        return storageProperties.s3.privateBucket to toObjectKey(trimmed)
    }

    private fun guessContentType(key: String): String = when {
        key.endsWith(".xlsx", ignoreCase = true) ->
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        key.endsWith(".csv", ignoreCase = true) -> "text/csv"
        else -> "application/octet-stream"
    }

    companion object {
        const val DEFAULT_PREFIX = "private/task"
    }
}
