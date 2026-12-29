package cc.miaooo.waves.common.storage

import java.io.InputStream

/**
 * 运行期存储路由器：依据 [WavesStorageProperties.provider] 动态委派至 [localStorage] 或 [s3Storage]。
 *
 * 刻意避免 `@ConditionalOnProperty`，确保 GraalVM Native Image 构建期不固化存储驱动。
 */
class RoutingObjectStorage(
    private val properties: WavesStorageProperties,
    private val localStorage: ObjectStorage,
    private val s3Storage: ObjectStorage,
) : ObjectStorage {

    private fun active(): ObjectStorage = if (properties.isS3()) s3Storage else localStorage

    override fun providerName(): String = active().providerName()

    override fun ensureBucket(bucket: String) = active().ensureBucket(bucket)

    override fun putObject(
        bucket: String,
        key: String,
        inputStream: InputStream,
        contentLength: Long,
        contentType: String,
    ): StoredObjectMeta = active().putObject(bucket, key, inputStream, contentLength, contentType)

    override fun getObject(bucket: String, key: String, range: ByteRange?): ObjectStream =
        active().getObject(bucket, key, range)

    override fun headObject(bucket: String, key: String): StoredObjectMeta? =
        active().headObject(bucket, key)

    override fun deleteObject(bucket: String, key: String) = active().deleteObject(bucket, key)

    override fun presignPut(
        bucket: String,
        key: String,
        contentType: String,
        expirySeconds: Long,
    ): PresignedUrl = active().presignPut(bucket, key, contentType, expirySeconds)

    override fun presignGet(bucket: String, key: String, expirySeconds: Long): PresignedUrl =
        active().presignGet(bucket, key, expirySeconds)
}
