package cc.miaooo.waves.task.storage

import cc.miaooo.waves.common.storage.S3ObjectStorage
import cc.miaooo.waves.common.storage.WavesStorageProperties
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

class S3TaskStorageTest {

    private lateinit var server: HttpServer
    private val objects = ConcurrentHashMap<String, ByteArray>()
    private lateinit var storageProps: WavesStorageProperties

    @TempDir
    lateinit var tempDir: Path

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath.trimStart('/')
            when (exchange.requestMethod) {
                "HEAD" -> exchange.sendResponseHeaders(if (objects.containsKey(path) || !path.contains('/')) 200 else 404, -1)
                "PUT" -> {
                    objects[path] = exchange.requestBody.readAllBytes()
                    exchange.sendResponseHeaders(200, -1)
                }
                "GET" -> {
                    val data = objects[path]
                    if (data == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        exchange.sendResponseHeaders(200, data.size.toLong())
                        exchange.responseBody.use { it.write(data) }
                    }
                }
                "DELETE" -> {
                    objects.remove(path)
                    exchange.sendResponseHeaders(204, -1)
                }
                else -> exchange.sendResponseHeaders(405, -1)
            }
            exchange.close()
        }
        server.start()

        storageProps = WavesStorageProperties().apply {
            provider = "local"
            s3.endpoint = "http://127.0.0.1:${server.address.port}"
            s3.accessKey = "ak"
            s3.secretKey = "sk"
            s3.privateBucket = "waves-private"
            s3.autoCreateBuckets = false
        }
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `uploads downloads and deletes xlsx in S3 private bucket`() {
        val s3Storage = S3TaskStorage(S3ObjectStorage(storageProps.s3), storageProps)
        val payload = "excel-bytes".toByteArray()

        val url = s3Storage.upload(ByteArrayInputStream(payload), "TASK-001-output.xlsx")
        assertThat(url).isEqualTo("s3://waves-private/private/task/TASK-001-output.xlsx")
        assertThat(objects["waves-private/private/task/TASK-001-output.xlsx"]).isEqualTo(payload)

        s3Storage.download(url).use { input ->
            assertThat(input.readAllBytes()).isEqualTo(payload)
        }

        s3Storage.delete(url)
        assertThatThrownBy { s3Storage.download(url) }
            .isInstanceOf(FileNotFoundException::class.java)
    }

    @Test
    fun `routing storage dispatches by URL scheme and runtime provider`() {
        val local = LocalTaskStorage(tempDir.toString()).also { it.init() }
        val s3 = S3TaskStorage(S3ObjectStorage(storageProps.s3), storageProps)
        val router = RoutingTaskStorage(local, s3, storageProps, "local")

        val localUrl = router.upload(ByteArrayInputStream("local-file".toByteArray()), "L-1.xlsx")
        assertThat(localUrl).startsWith("file:")

        storageProps.provider = "s3"
        val s3Url = router.upload(ByteArrayInputStream("s3-file".toByteArray()), "S-1.xlsx")
        assertThat(s3Url).startsWith("s3://waves-private/private/task/S-1.xlsx")

        // 切回 local 后仍可按 scheme 读出历史 S3 文件
        storageProps.provider = "local"
        router.download(localUrl).use { assertThat(String(it.readAllBytes())).isEqualTo("local-file") }
        router.download(s3Url).use { assertThat(String(it.readAllBytes())).isEqualTo("s3-file") }

        router.delete(localUrl)
        router.delete(s3Url)
    }
}
