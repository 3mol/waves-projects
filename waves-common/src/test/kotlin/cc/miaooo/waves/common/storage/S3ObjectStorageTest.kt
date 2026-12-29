package cc.miaooo.waves.common.storage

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
import java.util.concurrent.atomic.AtomicInteger

class S3ObjectStorageTest {

    private lateinit var server: HttpServer
    private lateinit var endpoint: String
    private val buckets = ConcurrentHashMap.newKeySet<String>()
    private val objects = ConcurrentHashMap<String, Pair<String, ByteArray>>()
    private val bucketCreateCount = AtomicInteger(0)
    private val lastAuthHeader = ConcurrentHashMap<String, String>()
    private val lastPayloadSha = ConcurrentHashMap<String, String>()

    @TempDir
    lateinit var tempDir: Path

    @BeforeEach
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath.trimStart('/')
            val method = exchange.requestMethod
            exchange.requestHeaders.getFirst("Authorization")?.let { lastAuthHeader["$method /$path"] = it }
            exchange.requestHeaders.getFirst("x-amz-content-sha256")?.let { lastPayloadSha["$method /$path"] = it }

            val slashIdx = path.indexOf('/')
            if (slashIdx < 0) {
                val bucket = path
                when (method) {
                    "HEAD" -> {
                        val status = if (buckets.contains(bucket)) 200 else 404
                        exchange.sendResponseHeaders(status, -1)
                    }
                    "PUT" -> {
                        buckets.add(bucket)
                        bucketCreateCount.incrementAndGet()
                        exchange.sendResponseHeaders(200, -1)
                    }
                    else -> exchange.sendResponseHeaders(405, -1)
                }
                exchange.close()
                return@createContext
            }

            when (method) {
                "PUT" -> {
                    val bytes = exchange.requestBody.readAllBytes()
                    val ct = exchange.requestHeaders.getFirst("Content-Type") ?: "application/octet-stream"
                    objects[path] = ct to bytes
                    exchange.responseHeaders.add("ETag", "\"etag-${bytes.size}\"")
                    exchange.sendResponseHeaders(200, -1)
                }
                "HEAD" -> {
                    val entry = objects[path]
                    if (entry == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        exchange.responseHeaders.add("Content-Type", entry.first)
                        exchange.responseHeaders.add("Content-Length", entry.second.size.toString())
                        exchange.responseHeaders.add("ETag", "\"etag-${entry.second.size}\"")
                        exchange.sendResponseHeaders(200, -1)
                    }
                }
                "GET" -> {
                    val entry = objects[path]
                    if (entry == null) {
                        exchange.sendResponseHeaders(404, -1)
                    } else {
                        val bytes = entry.second
                        val rangeHeader = exchange.requestHeaders.getFirst("Range")
                        exchange.responseHeaders.add("Content-Type", entry.first)
                        exchange.responseHeaders.add("ETag", "\"etag-${bytes.size}\"")
                        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                            val parts = rangeHeader.removePrefix("bytes=").split('-')
                            val start = parts[0].toInt()
                            val end = parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.toInt() ?: (bytes.size - 1)
                            val slice = bytes.copyOfRange(start, end + 1)
                            exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${bytes.size}")
                            exchange.sendResponseHeaders(206, slice.size.toLong())
                            exchange.responseBody.use { it.write(slice) }
                        } else {
                            exchange.sendResponseHeaders(200, bytes.size.toLong())
                            exchange.responseBody.use { it.write(bytes) }
                        }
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
        endpoint = "http://127.0.0.1:${server.address.port}"
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `auto-creates bucket, streams put, reads full and range, heads, deletes, and presigns with publicEndpoint`() {
        val props = S3StorageProperties().apply {
            this.endpoint = this@S3ObjectStorageTest.endpoint
            this.publicEndpoint = "https://public-s3.example.com"
            this.region = "us-east-1"
            this.accessKey = "test-ak"
            this.secretKey = "test-sk"
            this.pathStyleAccess = true
            this.autoCreateBuckets = true
        }
        val storage = S3ObjectStorage(props)
        val payload = "hello-rustfs-video-bytes".toByteArray()

        val meta = storage.putObject(
            bucket = "waves-public",
            key = "public/goods/clip.mp4",
            inputStream = ByteArrayInputStream(payload),
            contentLength = payload.size.toLong(),
            contentType = "video/mp4",
        )
        assertThat(meta.eTag).isEqualTo("\"etag-${payload.size}\"")
        assertThat(bucketCreateCount.get()).isEqualTo(1)
        assertThat(lastAuthHeader["PUT /waves-public/public/goods/clip.mp4"])
            .startsWith("AWS4-HMAC-SHA256 Credential=test-ak/")
        assertThat(lastPayloadSha["PUT /waves-public/public/goods/clip.mp4"])
            .isEqualTo("UNSIGNED-PAYLOAD")

        val head = storage.headObject("waves-public", "public/goods/clip.mp4")
        assertThat(head).isNotNull
        assertThat(head!!.contentType).isEqualTo("video/mp4")
        assertThat(head.contentLength).isEqualTo(payload.size.toLong())

        storage.getObject("waves-public", "public/goods/clip.mp4").use { stream ->
            assertThat(stream.partial).isFalse()
            assertThat(stream.inputStream.readAllBytes()).isEqualTo(payload)
        }

        storage.getObject("waves-public", "public/goods/clip.mp4", ByteRange(6, 11)).use { stream ->
            assertThat(stream.partial).isTrue()
            assertThat(stream.rangeStart).isEqualTo(6L)
            assertThat(stream.rangeEndInclusive).isEqualTo(11L)
            assertThat(stream.totalSize).isEqualTo(payload.size.toLong())
            assertThat(String(stream.inputStream.readAllBytes())).isEqualTo("rustfs")
        }

        val presignedPut = storage.presignPut("waves-public", "public/goods/clip.mp4", "video/mp4", 300)
        assertThat(presignedPut.url).startsWith("https://public-s3.example.com/waves-public/public/goods/clip.mp4?")

        val presignedGet = storage.presignGet("waves-private", "private/a.xlsx", 300)
        assertThat(presignedGet.url).startsWith("https://public-s3.example.com/waves-private/private/a.xlsx?")

        storage.deleteObject("waves-public", "public/goods/clip.mp4")
        assertThat(storage.headObject("waves-public", "public/goods/clip.mp4")).isNull()
        assertThatThrownBy {
            storage.getObject("waves-public", "public/goods/clip.mp4")
        }.isInstanceOf(StorageObjectNotFoundException::class.java)
    }

    @Test
    fun `routing storage switches provider dynamically at runtime`() {
        val props = WavesStorageProperties().apply {
            provider = "local"
            local.dir = tempDir.toString()
            s3.endpoint = endpoint
            s3.accessKey = "ak"
            s3.secretKey = "sk"
        }
        val local = LocalObjectStorage(tempDir.toString())
        val s3 = S3ObjectStorage(props.s3)
        val router = RoutingObjectStorage(props, local, s3)

        assertThat(router.providerName()).isEqualTo("local")
        router.putObject("b", "k1", ByteArrayInputStream("local".toByteArray()), 5, "text/plain")
        assertThat(local.headObject("b", "k1")).isNotNull
        assertThat(objects).isEmpty()

        props.provider = "s3"
        assertThat(router.providerName()).isEqualTo("s3")
        router.putObject("b", "k2", ByteArrayInputStream("cloud".toByteArray()), 5, "text/plain")
        assertThat(objects).containsKey("b/k2")
        assertThat(local.headObject("b", "k2")).isNull()
    }
}
