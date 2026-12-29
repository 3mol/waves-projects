package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.ConfirmUploadRequest
import cc.miaooo.waves.base.dto.PresignUploadRequest
import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.repository.InMemoryMediaAssetRepository
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.storage.LocalObjectStorage
import cc.miaooo.waves.common.storage.ObjectStorage
import cc.miaooo.waves.common.storage.PresignedUrl
import cc.miaooo.waves.common.storage.RoutingObjectStorage
import cc.miaooo.waves.common.storage.StoredObjectMeta
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.data.domain.PageRequest
import java.io.ByteArrayInputStream
import java.nio.file.Path

class MediaAssetServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private fun newFixture(): Triple<MediaAssetService, WavesStorageProperties, InMemoryMediaAssetRepository> {
        val props = WavesStorageProperties().apply {
            provider = "local"
            local.dir = tempDir.toString()
            s3.publicBucket = "waves-public"
            s3.privateBucket = "waves-private"
        }
        val repo = InMemoryMediaAssetRepository()
        val storage = LocalObjectStorage(tempDir.toString())
        val service = MediaAssetService(repo, storage, props)
        return Triple(service, props, repo)
    }

    @Test
    fun `validates allowed extensions, rejects svg html and oversized files`() {
        val (service, props, _) = newFixture()
        props.maxImageSizeBytes = 100L

        assertThatThrownBy {
            service.upload("xss.svg", "image/svg+xml", 10, ByteArrayInputStream("<svg/>".toByteArray()))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_UPLOAD_INVALID)

        assertThatThrownBy {
            service.upload("page.html", "text/html", 10, ByteArrayInputStream("<html/>".toByteArray()))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_UPLOAD_INVALID)

        assertThatThrownBy {
            service.upload("photo.png", "image/png", 101, ByteArrayInputStream(ByteArray(101)))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_UPLOAD_INVALID)

        assertThatThrownBy {
            service.upload("mismatch.png", "application/pdf", 10, ByteArrayInputStream(ByteArray(10)))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_UPLOAD_INVALID)

        assertThatThrownBy {
            service.presignUpload(PresignUploadRequest("a.png", "image/png", 10))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_PRESIGN_UNSUPPORTED)
    }

    @Test
    fun `upload list get public-private isolation and delete work properly`() {
        val (service, _, _) = newFixture()
        val imgBytes = byteArrayOf(1, 2, 3, 4, 5)
        val docBytes = "secret-doc".toByteArray()

        val pub = service.upload(
            originalName = "banner.png",
            contentType = "image/png",
            sizeBytes = imgBytes.size.toLong(),
            inputStream = ByteArrayInputStream(imgBytes),
            bizScope = AssetBizScope.GOODS,
            visibility = AssetVisibility.PUBLIC,
            tags = "主图,新品",
            requestOrigin = "http://work-pc:30080",
        )
        assertThat(pub.assetType).isEqualTo(AssetType.IMAGE)
        assertThat(pub.sha256).hasSize(64)
        assertThat(pub.accessPath).isEqualTo("/api/base/assets/public/${pub.assetCode}")
        assertThat(pub.accessUrl).isEqualTo("http://work-pc:30080/api/base/assets/public/${pub.assetCode}")

        val priv = service.upload(
            originalName = "contract.pdf",
            contentType = "application/pdf",
            sizeBytes = docBytes.size.toLong(),
            inputStream = ByteArrayInputStream(docBytes),
            bizScope = AssetBizScope.GENERAL,
            visibility = AssetVisibility.PRIVATE,
            requestOrigin = "http://192.168.1.50:30080",
        )
        assertThat(priv.accessPath).isEqualTo("/api/base/assets/${priv.assetCode}/download")
        assertThat(priv.accessUrl).isEqualTo("http://192.168.1.50:30080/api/base/assets/${priv.assetCode}/download")

        // 私有文件禁止走公开流式端点
        assertThatThrownBy { service.openPublicStream(priv.assetCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_NOT_FOUND)

        val page = service.list(AssetType.IMAGE, AssetBizScope.GOODS, null, "主图", PageRequest.of(0, 10))
        assertThat(page.total).isEqualTo(1)
        assertThat(page.content[0].assetCode).isEqualTo(pub.assetCode)

        service.deleteByCode(pub.assetCode)
        assertThatThrownBy { service.getByCode(pub.assetCode) }
            .isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.ASSET_NOT_FOUND)
    }

    @Test
    fun `presign confirm and S3 URL resolution support nginxProxyPrefix and fixed publicBaseUrl`() {
        val props = WavesStorageProperties().apply {
            provider = "s3"
            s3.nginxProxyPrefix = "/storage"
            s3.publicBucket = "waves-public"
        }
        val local = LocalObjectStorage(tempDir.toString())
        val fakeS3 = object : ObjectStorage by local {
            override fun providerName(): String = "s3"
            override fun presignPut(bucket: String, key: String, contentType: String, expirySeconds: Long): PresignedUrl =
                PresignedUrl("https://s3.example.com/$bucket/$key?sig=1", "PUT", mapOf("Content-Type" to contentType), 99999L)
            override fun headObject(bucket: String, key: String): StoredObjectMeta =
                StoredObjectMeta(bucket, key, "video/mp4", 42L, "\"etag\"")
        }
        val service = MediaAssetService(
            InMemoryMediaAssetRepository(),
            RoutingObjectStorage(props, local, fakeS3),
            props,
        )

        val ticket = service.presignUpload(PresignUploadRequest("demo.mp4", "video/mp4", 42L, AssetBizScope.GOODS, AssetVisibility.PUBLIC))
        assertThat(ticket.uploadUrl).startsWith("https://s3.example.com/waves-public/public/goods/")

        val confirmed = service.confirmUpload(ConfirmUploadRequest(ticket.assetCode, "abc123"), "http://work-pc:30080")
        assertThat(confirmed.accessPath).startsWith("/storage/public/goods/")
        assertThat(confirmed.accessUrl).startsWith("http://work-pc:30080/storage/public/goods/")

        props.s3.publicBaseUrl = "https://cdn.waves.shop"
        val withCdn = service.getByCode(ticket.assetCode, "http://work-pc:30080")
        assertThat(withCdn.accessPath).startsWith("https://cdn.waves.shop/public/goods/")
        assertThat(withCdn.accessUrl).startsWith("https://cdn.waves.shop/public/goods/")
    }
}
