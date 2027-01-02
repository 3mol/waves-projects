package cc.miaooo.waves.goods.sourcing

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthHeaders
import cc.miaooo.waves.common.security.WavesAuthProperties
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaRole
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaStatus
import cc.miaooo.waves.goods.sourcing.media.BaseAssetMediaUploader
import cc.miaooo.waves.goods.sourcing.media.HttpRemoteImageFetcher
import cc.miaooo.waves.goods.sourcing.media.LocalMockMediaUploader
import cc.miaooo.waves.goods.sourcing.media.SourcingImageCandidate
import cc.miaooo.waves.goods.sourcing.media.SourcingMediaIngestService
import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SourcingMediaAndBaseUploaderTest {

    @Test
    fun `buildCollectionName follows platform-offerId-title and truncates over 255 chars`() {
        assertThat(SourcingMediaIngestService.buildCollectionName("1688", "1016049101328", "披萨铲不锈钢蛋糕铲"))
            .isEqualTo("1688-1016049101328-披萨铲不锈钢蛋糕铲")

        val longTitle = "超长商品标题".repeat(80)
        val name = SourcingMediaIngestService.buildCollectionName("1688", "1016049101328", longTitle)
        assertThat(name).startsWith("1688-1016049101328-")
        assertThat(name.length).isEqualTo(255)
    }

    @Test
    fun `http image fetcher enforces SSRF, content-type whitelist, redirect, and size cap`() {
        assertThatThrownBy { HttpRemoteImageFetcher.validatePublicHttpUri(URI.create("ftp://example.com/a.jpg")) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.SOURCING_UPSTREAM_FAILED)
        assertThatThrownBy { HttpRemoteImageFetcher.validatePublicHttpUri(URI.create("http://127.0.0.1/a.jpg")) }
            .isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { HttpRemoteImageFetcher.validatePublicHttpUri(URI.create("http://192.168.1.1/a.jpg")) }
            .isInstanceOf(BusinessException::class.java)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok.png") { exchange ->
            val bytes = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "/ok.png")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/html") { exchange ->
            val bytes = "<html>nope</html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/huge.jpg") { exchange ->
            val bytes = ByteArray(2 * 1024 * 1024) { 1 }
            exchange.responseHeaders.add("Content-Type", "image/jpeg")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val props = SourcingProperties().apply { media.maxFileSizeMb = 1 }
            val fetcher = HttpRemoteImageFetcher(props, hostValidator = {})

            assertThat(fetcher.fetch("$base/ok.png").extension).isEqualTo("png")
            assertThat(fetcher.fetch("$base/redirect").extension).isEqualTo("png")
            assertThatThrownBy { fetcher.fetch("$base/html") }
                .isInstanceOf(BusinessException::class.java)
                .hasMessageContaining("不支持的图片类型")
            assertThatThrownBy { fetcher.fetch("$base/huge.jpg") }
                .isInstanceOf(BusinessException::class.java)
                .hasMessageContaining("超出上限")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `base asset uploader sends multipart with internal auth token and returns accessPath`() {
        val lastInternalToken = AtomicReference<String>()
        val lastBody = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/base/assets/upload") { exchange ->
            lastInternalToken.set(exchange.requestHeaders.getFirst(AuthHeaders.HEADER_INTERNAL_TOKEN))
            lastBody.set(exchange.requestBody.readAllBytes().decodeToString())
            val resp = """
                {
                  "code": 200,
                  "message": "success",
                  "data": {
                    "assetCode": "AST-20270102-ABCD1234",
                    "accessPath": "/storage/waves-dev-public/public/goods/2027/01/abc.jpg",
                    "accessUrl": "http://waves-base:8080/storage/waves-dev-public/public/goods/2027/01/abc.jpg",
                    "contentType": "image/jpeg",
                    "sizeBytes": 42
                  }
                }
            """.trimIndent().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val authProps = WavesAuthProperties().apply { internalSecret = "test-internal-secret-32-bytes-long!" }
            val uploader = BaseAssetMediaUploader(
                baseServiceUrl = "http://127.0.0.1:${server.address.port}",
                authProperties = authProps,
                serviceName = "waves-trade",
            )
            val result = uploader.upload(
                fileName = "main.jpg",
                bytes = byteArrayOf(1, 2, 3),
                contentType = "image/jpeg",
                collectionTag = "1688-1016049101328-披萨铲",
            )
            assertThat(result.assetCode).isEqualTo("AST-20270102-ABCD1234")
            assertThat(result.accessPath).isEqualTo("/storage/waves-dev-public/public/goods/2027/01/abc.jpg")
            assertThat(lastInternalToken.get()).isNotBlank()
            assertThat(lastBody.get())
                .contains("name=\"bizScope\"")
                .contains("GOODS")
                .contains("name=\"visibility\"")
                .contains("PUBLIC")
                .contains("1688-1016049101328-披萨铲")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `ingest deduplicates images, degrades failed image, and retry recovers it`() {
        val flakyHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/main.jpg") { exchange ->
            val bytes = "main-img".toByteArray()
            exchange.responseHeaders.add("Content-Type", "image/jpeg")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/flaky.jpg") { exchange ->
            if (flakyHits.incrementAndGet() == 1) {
                exchange.sendResponseHeaders(502, -1)
                exchange.close()
            } else {
                val bytes = "recovered-img".toByteArray()
                exchange.responseHeaders.add("Content-Type", "image/jpeg")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val props = SourcingProperties().apply { media.defaultUploader = LocalMockMediaUploader.CODE }
            val ingest = SourcingMediaIngestService(
                uploaders = listOf(LocalMockMediaUploader()),
                remoteImageFetcher = HttpRemoteImageFetcher(props, hostValidator = {}),
                sourcingProperties = props,
            )

            val first = ingest.ingestForOffer(
                platform = "1688",
                offerId = "1016049101328",
                title = "披萨铲",
                candidates = listOf(
                    SourcingImageCandidate("$base/main.jpg", SourcingMediaRole.MAIN, 0),
                    SourcingImageCandidate("$base/main.jpg", SourcingMediaRole.SKU, 0),
                    SourcingImageCandidate("$base/flaky.jpg", SourcingMediaRole.SKU, 1),
                ),
                existingAssets = emptyList(),
                uploaderCode = LocalMockMediaUploader.CODE,
            )
            assertThat(first.collectionName).isEqualTo("1688-1016049101328-披萨铲")
            assertThat(first.readyCount).isEqualTo(1)
            assertThat(first.failedCount).isEqualTo(1)
            assertThat(first.assets.count { it.status == SourcingMediaStatus.FAILED }).isEqualTo(1)

            // Retry recovers flaky.jpg while keeping main.jpg intact
            val retried = ingest.retryFailed(
                platform = "1688",
                offerId = "1016049101328",
                collectionName = first.collectionName,
                existingAssets = first.assets,
                uploaderCode = LocalMockMediaUploader.CODE,
            )
            assertThat(retried.readyCount).isEqualTo(2)
            assertThat(retried.failedCount).isEqualTo(0)
            assertThat(retried.sourceUrlToAccessPath).containsKey("$base/flaky.jpg")
        } finally {
            server.stop(0)
        }
    }
}
