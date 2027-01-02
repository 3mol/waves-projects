package cc.miaooo.waves.goods.sourcing.media

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.goods.sourcing.config.SourcingProperties
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaAssetDto
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaRole
import cc.miaooo.waves.goods.sourcing.dto.SourcingMediaStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.Executors

data class SourcingImageCandidate(
    val sourceUrl: String,
    val role: SourcingMediaRole,
    val sortOrder: Int,
)

data class SourcingMediaIngestResult(
    val collectionName: String,
    val assets: List<SourcingMediaAssetDto>,
    val sourceUrlToAccessPath: Map<String, String>,
    val sourceUrlToAssetCode: Map<String, String>,
    val readyCount: Int,
    val failedCount: Int,
)

/**
 * 采集图片转存至 `waves-base` 素材中心服务：
 * - 集合标签规范：`{platform}-{offerId}-{title}`（超 255 字符截断 title 保留前缀）；
 * - 按 `sourceUrlHash`（SHA-256）去重，已 `READY` 直接复用，不重复上传 RustFS；
 * - 单图失败降级记录 `FAILED` 不中断整商品落草稿箱，支持一键重试。
 */
@Service
class SourcingMediaIngestService(
    private val uploaders: List<SourcingMediaUploader>,
    private val remoteImageFetcher: RemoteImageFetcher,
    private val sourcingProperties: SourcingProperties,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun listUploaders(): List<SourcingMediaUploader> = uploaders

    fun resolveUploader(code: String?): SourcingMediaUploader {
        val target = code?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: sourcingProperties.media.defaultUploader.trim().uppercase().ifEmpty { BaseAssetMediaUploader.CODE }
        return uploaders.firstOrNull { it.providerCode.equals(target, ignoreCase = true) }
            ?: throw BusinessException(BusinessException.SOURCING_PROVIDER_UNAVAILABLE, "不支持的素材上传通道: $target")
    }

    fun requireAvailableUploader(code: String?): SourcingMediaUploader {
        val uploader = resolveUploader(code)
        val reason = uploader.unavailableReason()
        if (reason != null) {
            throw BusinessException(BusinessException.SOURCING_PROVIDER_UNAVAILABLE, reason)
        }
        return uploader
    }

    fun ingestForOffer(
        platform: String,
        offerId: String,
        title: String,
        candidates: List<SourcingImageCandidate>,
        existingAssets: List<SourcingMediaAssetDto>,
        uploaderCode: String?,
    ): SourcingMediaIngestResult {
        val collectionName = buildCollectionName(platform, offerId, title)
        val uploader = requireAvailableUploader(uploaderCode)

        val existingByHash = existingAssets.associateBy { it.sourceUrlHash }
        val deduped = LinkedHashMap<String, SourcingImageCandidate>()
        for (c in candidates) {
            val clean = c.sourceUrl.trim()
            if (clean.isEmpty()) continue
            val hash = sha256(clean)
            if (!deduped.containsKey(hash)) {
                deduped[hash] = c.copy(sourceUrl = clean)
            }
        }
        val maxImages = sourcingProperties.media.maxImagesPerOffer.coerceAtLeast(1)
        val limited = deduped.entries.take(maxImages)

        val mergedAssets = LinkedHashMap<String, SourcingMediaAssetDto>()
        val pending = mutableListOf<Pair<String, SourcingImageCandidate>>()

        // 保留既有资产记录，避免重采丢弃历史素材映射
        existingAssets.forEach { if (it.sourceUrlHash.isNotBlank()) mergedAssets[it.sourceUrlHash] = it }

        for ((hash, candidate) in limited) {
            val existing = existingByHash[hash]
            if (existing != null && existing.status == SourcingMediaStatus.READY && !existing.accessPath.isNullOrBlank()) {
                mergedAssets[hash] = existing
            } else {
                pending.add(hash to candidate)
            }
        }

        if (pending.isNotEmpty()) {
            val uploaded = uploadConcurrently(platform, offerId, collectionName, uploader, pending)
            uploaded.forEach { asset -> mergedAssets[asset.sourceUrlHash] = asset }
        }

        return summarize(collectionName, mergedAssets.values.toList())
    }

    fun retryFailed(
        platform: String,
        offerId: String,
        collectionName: String,
        existingAssets: List<SourcingMediaAssetDto>,
        uploaderCode: String? = null,
    ): SourcingMediaIngestResult {
        val failed = existingAssets.filter { it.status == SourcingMediaStatus.FAILED && it.sourceUrl.isNotBlank() }
        if (failed.isEmpty()) {
            return summarize(collectionName, existingAssets)
        }
        val preferred = uploaderCode ?: failed.firstOrNull()?.uploaderProvider?.takeIf { it.isNotBlank() }
        val uploader = requireAvailableUploader(preferred)
        val pending = failed.map { it.sourceUrlHash to SourcingImageCandidate(it.sourceUrl, it.role, it.sortOrder) }
        val retried = uploadConcurrently(platform, offerId, collectionName, uploader, pending)
            .associateBy { it.sourceUrlHash }

        val updated = existingAssets.map { retried[it.sourceUrlHash] ?: it }
        return summarize(collectionName, updated)
    }

    private fun uploadConcurrently(
        platform: String,
        offerId: String,
        collectionName: String,
        uploader: SourcingMediaUploader,
        items: List<Pair<String, SourcingImageCandidate>>,
    ): List<SourcingMediaAssetDto> {
        val poolSize = sourcingProperties.media.downloadConcurrency.coerceIn(1, 8).coerceAtMost(items.size)
        val executor = Executors.newFixedThreadPool(poolSize)
        return try {
            val tasks = items.map { (hash, candidate) ->
                Callable { uploadOne(platform, offerId, collectionName, uploader, hash, candidate) }
            }
            executor.invokeAll(tasks).map { it.get() }
        } finally {
            executor.shutdown()
        }
    }

    private fun uploadOne(
        platform: String,
        offerId: String,
        collectionName: String,
        uploader: SourcingMediaUploader,
        sourceUrlHash: String,
        candidate: SourcingImageCandidate,
    ): SourcingMediaAssetDto = try {
        val fetched = if (uploader.providerCode == LocalMockMediaUploader.CODE && isMockUrl(candidate.sourceUrl)) {
            FetchedImage(
                bytes = "mock-image:${candidate.sourceUrl}".toByteArray(StandardCharsets.UTF_8),
                contentType = "image/jpeg",
                extension = "jpg",
            )
        } else {
            remoteImageFetcher.fetch(candidate.sourceUrl)
        }
        val fileName = "${platform.lowercase()}-${offerId}-${candidate.role.name.lowercase()}-${sourceUrlHash.take(8)}.${fetched.extension}"
        val uploaded = uploader.upload(
            fileName = fileName,
            bytes = fetched.bytes,
            contentType = fetched.contentType,
            collectionTag = collectionName,
        )
        SourcingMediaAssetDto(
            sourceUrl = candidate.sourceUrl,
            sourceUrlHash = sourceUrlHash,
            role = candidate.role,
            sortOrder = candidate.sortOrder,
            uploaderProvider = uploaded.uploaderProvider,
            assetCode = uploaded.assetCode,
            accessPath = uploaded.accessPath,
            contentType = uploaded.contentType,
            sizeBytes = uploaded.sizeBytes,
            status = SourcingMediaStatus.READY,
            errorMessage = null,
        )
    } catch (ex: Exception) {
        log.warn("1688 图片归档素材中心失败: offerId={}, url={}, reason={}", offerId, candidate.sourceUrl, ex.message)
        SourcingMediaAssetDto(
            sourceUrl = candidate.sourceUrl,
            sourceUrlHash = sourceUrlHash,
            role = candidate.role,
            sortOrder = candidate.sortOrder,
            uploaderProvider = uploader.providerCode,
            status = SourcingMediaStatus.FAILED,
            errorMessage = (ex.message ?: "图片上传失败").take(500),
        )
    }

    private fun summarize(collectionName: String, assets: List<SourcingMediaAssetDto>): SourcingMediaIngestResult {
        val sorted = assets.sortedWith(compareBy({ it.role.ordinal }, { it.sortOrder }))
        val urlMap = LinkedHashMap<String, String>()
        val codeMap = LinkedHashMap<String, String>()
        var ready = 0
        var failed = 0
        for (asset in sorted) {
            if (asset.status == SourcingMediaStatus.READY && !asset.accessPath.isNullOrBlank()) {
                urlMap[asset.sourceUrl] = asset.accessPath
                if (!asset.assetCode.isNullOrBlank()) {
                    codeMap[asset.sourceUrl] = asset.assetCode
                }
                ready++
            } else {
                failed++
            }
        }
        return SourcingMediaIngestResult(
            collectionName = collectionName,
            assets = sorted,
            sourceUrlToAccessPath = urlMap,
            sourceUrlToAssetCode = codeMap,
            readyCount = ready,
            failedCount = failed,
        )
    }

    private fun isMockUrl(url: String): Boolean =
        url.startsWith("mock://", ignoreCase = true) || url.contains(".waves.local/", ignoreCase = true)

    companion object {
        const val MAX_COLLECTION_NAME_LENGTH = 255

        fun buildCollectionName(platform: String, offerId: String, title: String): String {
            val prefix = "${platform.trim().lowercase()}-${offerId.trim()}-"
            val cleanTitle = title.trim().replace(Regex("\\s+"), " ")
            if (cleanTitle.isEmpty()) {
                return prefix.trimEnd('-').take(MAX_COLLECTION_NAME_LENGTH)
            }
            val combined = prefix + cleanTitle
            return if (combined.length <= MAX_COLLECTION_NAME_LENGTH) {
                combined
            } else {
                val allowed = (MAX_COLLECTION_NAME_LENGTH - prefix.length).coerceAtLeast(0)
                prefix + cleanTitle.take(allowed)
            }
        }

        fun sha256(value: String): String =
            LocalMockMediaUploader.sha256Hex(value.toByteArray(StandardCharsets.UTF_8))
    }
}
