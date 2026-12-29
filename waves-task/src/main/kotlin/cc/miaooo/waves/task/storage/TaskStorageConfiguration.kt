package cc.miaooo.waves.task.storage

import cc.miaooo.waves.common.storage.S3ObjectStorage
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary
import java.io.InputStream

/**
 * 任务文件存储运行期路由器：
 * - 上传时：当 `waves.storage.provider=s3` 或 `waves.task.storage.profile=s3` 时走 [s3TaskStorage]，否则走 [localTaskStorage]；
 * - 下载/删除时：按 URL scheme 自动分派（`s3://` → S3，`file:` → 本地），兼容历史任务记录无缝升级。
 */
class RoutingTaskStorage(
    private val localTaskStorage: LocalTaskStorage,
    private val s3TaskStorage: S3TaskStorage,
    private val storageProperties: WavesStorageProperties,
    private val legacyTaskStorageProfile: String = "local",
) : TaskStorage {

    private fun useS3(): Boolean =
        storageProperties.isS3() || legacyTaskStorageProfile.trim().equals("s3", ignoreCase = true)

    override fun upload(inputStream: InputStream, key: String): String =
        if (useS3()) s3TaskStorage.upload(inputStream, key) else localTaskStorage.upload(inputStream, key)

    override fun download(url: String): InputStream = when {
        url.startsWith("s3://", ignoreCase = true) -> s3TaskStorage.download(url)
        url.startsWith("file:", ignoreCase = true) -> localTaskStorage.download(url)
        useS3() -> s3TaskStorage.download(url)
        else -> localTaskStorage.download(url)
    }

    override fun delete(url: String) {
        when {
            url.startsWith("s3://", ignoreCase = true) -> s3TaskStorage.delete(url)
            url.startsWith("file:", ignoreCase = true) -> localTaskStorage.delete(url)
            useS3() -> s3TaskStorage.delete(url)
            else -> localTaskStorage.delete(url)
        }
    }
}

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WavesStorageProperties::class)
class TaskStorageConfiguration {

    @Bean
    fun localTaskStorage(
        @Value("\${waves.task.storage.local.dir:./data/task-files}") dir: String,
    ): LocalTaskStorage = LocalTaskStorage(dir)

    @Bean
    fun s3TaskStorage(storageProperties: WavesStorageProperties): S3TaskStorage =
        S3TaskStorage(S3ObjectStorage(storageProperties.s3), storageProperties)

    @Bean
    @Primary
    fun taskStorage(
        localTaskStorage: LocalTaskStorage,
        s3TaskStorage: S3TaskStorage,
        storageProperties: WavesStorageProperties,
        @Value("\${waves.task.storage.profile:local}") legacyProfile: String,
    ): TaskStorage = RoutingTaskStorage(localTaskStorage, s3TaskStorage, storageProperties, legacyProfile)
}
