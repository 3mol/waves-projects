package cc.miaooo.waves.task.storage

import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

/**
 * 本地文件系统实现。默认启用（`waves.task.storage.profile != "s3"`）。
 *
 * 文件写到 [dir] 下；URL 形如 `file:///absolute/path/to/file.xlsx`，
 * 由 [urlToFile] 反向解析回 File —— upload 返回的 URL 可直接喂给 download/delete。
 */
@Component
@ConditionalOnProperty(name = ["waves.task.storage.profile"], havingValue = "local", matchIfMissing = true)
class LocalTaskStorage(
    @Value("\${waves.task.storage.local.dir:./data/task-files}") private val dir: String,
) : TaskStorage {

    private val log = LoggerFactory.getLogger(javaClass)
    private lateinit var root: Path

    @PostConstruct
    fun init() {
        root = Path.of(dir).toAbsolutePath().normalize()
        Files.createDirectories(root)
        log.info("LocalTaskStorage initialized at {}", root)
    }

    override fun upload(inputStream: InputStream, key: String): String {
        val target = root.resolve(key)
        Files.createDirectories(target.parent)
        inputStream.use { input ->
            Files.newOutputStream(target).use { output ->
                input.copyTo(output)
            }
        }
        return target.toUri().toString()
    }

    override fun download(url: String): InputStream {
        val file = urlToFile(url)
        if (!file.exists()) throw FileNotFoundException(url, file.absolutePath)
        return FileInputStream(file)
    }

    override fun delete(url: String) {
        val file = urlToFile(url)
        if (file.exists()) {
            val ok = file.delete()
            if (!ok) log.warn("failed to delete: {}", file.absolutePath)
        }
    }

    fun rootDir(): File = root.toFile()

    private fun urlToFile(url: String): File {
        // LocalTaskStorage 自己 upload 时返回的是 `file:///abs/path` URI
        val uri = runCatching { URI.create(url) }.getOrNull()
        return if (uri != null && uri.scheme == "file") {
            Path.of(uri).toFile()
        } else {
            // 兜底：当作相对 root 的 key（兼容直接传 key 的调用）
            root.resolve(url).toFile()
        }
    }
}

class FileNotFoundException(val key: String, val absolutePath: String) : RuntimeException(
    "task file not found: key=$key, path=$absolutePath"
)
