package cc.miaooo.waves.common.storage

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * 本地目录对象存储实现：
 * - 文件落盘 `<root>/<bucket>/<key>`，严格校验路径规范化防止目录穿越；
 * - 写入采用同目录临时文件 + 原子 move，避免读取半成品；
 * - 读取通过 [FileChannel] 支持 HTTP `Range` 分段流式返回（视频拖动播放）。
 */
class LocalObjectStorage(
    private val baseDir: String,
) : ObjectStorage {

    private val root: Path
        get() = Path.of(baseDir).toAbsolutePath().normalize()

    override fun providerName(): String = "local"

    override fun ensureBucket(bucket: String) {
        val bucketDir = resolveBucket(bucket)
        Files.createDirectories(bucketDir)
    }

    override fun putObject(
        bucket: String,
        key: String,
        inputStream: InputStream,
        contentLength: Long,
        contentType: String,
    ): StoredObjectMeta {
        val target = resolveObject(bucket, key)
        val parent = target.parent
        Files.createDirectories(parent)

        val tempFile = parent.resolve(".upload-${UUID.randomUUID()}.tmp")
        var written = 0L
        try {
            inputStream.use { input ->
                Files.newOutputStream(tempFile).use { output ->
                    written = input.copyTo(output)
                }
            }
            try {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (ex: Exception) {
            runCatching { Files.deleteIfExists(tempFile) }
            throw StorageOperationException("failed to write local object: bucket=$bucket, key=$key", ex)
        }

        val lastModified = runCatching { Files.getLastModifiedTime(target).toMillis() }.getOrDefault(0L)
        return StoredObjectMeta(
            bucket = bucket,
            key = key,
            contentType = contentType,
            contentLength = written,
            eTag = "\"local-$written-$lastModified\"",
        )
    }

    override fun getObject(bucket: String, key: String, range: ByteRange?): ObjectStream {
        val target = resolveObject(bucket, key)
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw StorageObjectNotFoundException(bucket, key)
        }

        val totalSize = Files.size(target)
        val lastModified = runCatching { Files.getLastModifiedTime(target).toMillis() }.getOrDefault(0L)
        val eTag = "\"local-$totalSize-$lastModified\""
        val probedType = runCatching { Files.probeContentType(target) }.getOrNull()

        if (range == null || totalSize == 0L) {
            return ObjectStream(
                inputStream = Files.newInputStream(target),
                contentType = probedType,
                contentLength = totalSize,
                totalSize = totalSize,
                rangeStart = 0L,
                rangeEndInclusive = if (totalSize == 0L) 0L else totalSize - 1L,
                partial = false,
                eTag = eTag,
            )
        }

        val start = range.start.coerceAtMost(totalSize - 1L)
        val end = (range.endInclusive ?: (totalSize - 1L)).coerceAtMost(totalSize - 1L)
        val length = (end - start + 1L).coerceAtLeast(0L)
        val channel = FileChannel.open(target, StandardOpenOption.READ)
        try {
            channel.position(start)
        } catch (ex: Exception) {
            channel.close()
            throw StorageOperationException("failed to seek local object: bucket=$bucket, key=$key", ex)
        }

        return ObjectStream(
            inputStream = BoundedFileChannelInputStream(channel, length),
            contentType = probedType,
            contentLength = length,
            totalSize = totalSize,
            rangeStart = start,
            rangeEndInclusive = end,
            partial = true,
            eTag = eTag,
        )
    }

    override fun headObject(bucket: String, key: String): StoredObjectMeta? {
        val target = resolveObject(bucket, key)
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            return null
        }
        val size = Files.size(target)
        val lastModified = runCatching { Files.getLastModifiedTime(target).toMillis() }.getOrDefault(0L)
        val probedType = runCatching { Files.probeContentType(target) }.getOrNull()
        return StoredObjectMeta(
            bucket = bucket,
            key = key,
            contentType = probedType,
            contentLength = size,
            eTag = "\"local-$size-$lastModified\"",
        )
    }

    override fun deleteObject(bucket: String, key: String) {
        val target = resolveObject(bucket, key)
        runCatching { Files.deleteIfExists(target) }
            .onFailure { ex ->
                throw StorageOperationException("failed to delete local object: bucket=$bucket, key=$key", ex)
            }
    }

    override fun presignPut(bucket: String, key: String, contentType: String, expirySeconds: Long): PresignedUrl {
        throw UnsupportedOperationException("local storage does not support S3 presigned URLs")
    }

    override fun presignGet(bucket: String, key: String, expirySeconds: Long): PresignedUrl {
        throw UnsupportedOperationException("local storage does not support S3 presigned URLs")
    }

    fun rootPath(): Path = root

    private fun resolveBucket(bucket: String): Path {
        val normalized = bucket.trim()
        if (normalized.isEmpty() || normalized.contains('/') || normalized.contains('\\') || normalized.contains("..")) {
            throw StorageOperationException("invalid storage bucket name: $bucket")
        }
        val base = root
        val resolved = base.resolve(normalized).normalize()
        if (!resolved.startsWith(base)) {
            throw StorageOperationException("invalid storage bucket path: $bucket")
        }
        return resolved
    }

    private fun resolveObject(bucket: String, key: String): Path {
        val cleanKey = key.trim().trimStart('/')
        if (cleanKey.isEmpty() || cleanKey.contains('\\') || cleanKey.contains('\u0000')) {
            throw StorageOperationException("invalid storage object key: $key")
        }
        val bucketDir = resolveBucket(bucket)
        val resolved = bucketDir.resolve(cleanKey).normalize()
        if (!resolved.startsWith(bucketDir) || resolved == bucketDir) {
            throw StorageOperationException("path traversal rejected for storage object key: $key")
        }
        return resolved
    }

    private class BoundedFileChannelInputStream(
        private val channel: FileChannel,
        private var remaining: Long,
    ) : InputStream() {
        private val singleByte = ByteBuffer.allocate(1)

        override fun read(): Int {
            if (remaining <= 0L) return -1
            singleByte.clear()
            val n = channel.read(singleByte)
            if (n <= 0) return -1
            remaining -= n
            return singleByte.get(0).toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (remaining <= 0L) return -1
            val toRead = len.toLong().coerceAtMost(remaining).toInt()
            val n = channel.read(ByteBuffer.wrap(b, off, toRead))
            if (n <= 0) return -1
            remaining -= n
            return n
        }

        override fun close() {
            try {
                channel.close()
            } catch (_: IOException) {
                // ignore close errors
            }
        }
    }
}
