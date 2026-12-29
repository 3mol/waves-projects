package cc.miaooo.waves.common.storage

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.URI
import java.time.Instant

class AwsSigV4SignerTest {

    @Test
    fun `builds path-style and virtual-hosted-style URIs with RFC3986 encoding`() {
        val pathUri = AwsSigV4Signer.buildObjectUri(
            endpoint = "http://rustfs-svc.rustfs.svc.cluster.local:9000",
            bucket = "waves-public",
            key = "public/goods/2026/12/测试 图片~1.png",
            pathStyleAccess = true,
        )
        assertThat(pathUri.toString())
            .isEqualTo("http://rustfs-svc.rustfs.svc.cluster.local:9000/waves-public/public/goods/2026/12/%E6%B5%8B%E8%AF%95%20%E5%9B%BE%E7%89%87~1.png")

        val virtualUri = AwsSigV4Signer.buildObjectUri(
            endpoint = "https://oss-cn-hangzhou.aliyuncs.com",
            bucket = "waves-public",
            key = "public/goods/hello world.jpg",
            pathStyleAccess = false,
        )
        assertThat(virtualUri.toString())
            .isEqualTo("https://waves-public.oss-cn-hangzhou.aliyuncs.com/public/goods/hello%20world.jpg")

        val bucketPathUri = AwsSigV4Signer.buildBucketUri(
            endpoint = "http://localhost:9000",
            bucket = "waves-private",
            pathStyleAccess = true,
        )
        assertThat(bucketPathUri.toString()).isEqualTo("http://localhost:9000/waves-private")

        val bucketVirtualUri = AwsSigV4Signer.buildBucketUri(
            endpoint = "https://s3.ap-southeast-1.amazonaws.com",
            bucket = "waves-private",
            pathStyleAccess = false,
        )
        assertThat(bucketVirtualUri.toString()).isEqualTo("https://waves-private.s3.ap-southeast-1.amazonaws.com/")
    }

    @Test
    fun `hostHeaderValue omits default ports and keeps custom ports`() {
        assertThat(AwsSigV4Signer.hostHeaderValue(URI.create("http://example.com:80/a"))).isEqualTo("example.com")
        assertThat(AwsSigV4Signer.hostHeaderValue(URI.create("https://example.com:443/a"))).isEqualTo("example.com")
        assertThat(AwsSigV4Signer.hostHeaderValue(URI.create("http://rustfs-svc:9000/a"))).isEqualTo("rustfs-svc:9000")
    }

    @Test
    fun `signHeaders produces deterministic SigV4 Authorization without restricted host header`() {
        val uri = URI.create("http://rustfs-svc.rustfs.svc.cluster.local:9000/waves-public/test.png")
        val instant = Instant.parse("2026-12-29T10:15:30Z")

        val h1 = AwsSigV4Signer.signHeaders(
            method = "PUT",
            uri = uri,
            headers = mapOf("Content-Type" to "image/png"),
            payloadHash = AwsSigV4Signer.UNSIGNED_PAYLOAD,
            accessKey = "ak-test",
            secretKey = "sk-test",
            region = "us-east-1",
            instant = instant,
        )
        val h2 = AwsSigV4Signer.signHeaders(
            method = "PUT",
            uri = uri,
            headers = mapOf("Content-Type" to "image/png"),
            payloadHash = AwsSigV4Signer.UNSIGNED_PAYLOAD,
            accessKey = "ak-test",
            secretKey = "sk-test",
            region = "us-east-1",
            instant = instant,
        )

        assertThat(h1).isEqualTo(h2)
        assertThat(h1).doesNotContainKey("host").doesNotContainKey("Host")
        assertThat(h1["x-amz-date"]).isEqualTo("20261229T101530Z")
        assertThat(h1["x-amz-content-sha256"]).isEqualTo("UNSIGNED-PAYLOAD")
        assertThat(h1["Authorization"])
            .startsWith("AWS4-HMAC-SHA256 Credential=ak-test/20261229/us-east-1/s3/aws4_request, SignedHeaders=content-type;host;x-amz-content-sha256;x-amz-date, Signature=")
    }

    @Test
    fun `presignUrl includes expected SigV4 query parameters and expiry`() {
        val uri = URI.create("https://files.example.com/waves-public/video.mp4")
        val instant = Instant.parse("2026-12-29T12:00:00Z")

        val presigned = AwsSigV4Signer.presignUrl(
            method = "PUT",
            uri = uri,
            accessKey = "ak",
            secretKey = "sk",
            region = "auto",
            expirySeconds = 600,
            instant = instant,
            extraSignedHeaders = mapOf("Content-Type" to "video/mp4"),
        )

        assertThat(presigned.method).isEqualTo("PUT")
        assertThat(presigned.headers).containsEntry("Content-Type", "video/mp4")
        assertThat(presigned.expiresAtEpochSeconds).isEqualTo(instant.epochSecond + 600)
        assertThat(presigned.url)
            .startsWith("https://files.example.com/waves-public/video.mp4?")
            .contains("X-Amz-Algorithm=AWS4-HMAC-SHA256")
            .contains("X-Amz-Credential=ak%2F20261229%2Fauto%2Fs3%2Faws4_request")
            .contains("X-Amz-Date=20261229T120000Z")
            .contains("X-Amz-Expires=600")
            .contains("X-Amz-SignedHeaders=content-type%3Bhost")
            .contains("&X-Amz-Signature=")
    }
}
