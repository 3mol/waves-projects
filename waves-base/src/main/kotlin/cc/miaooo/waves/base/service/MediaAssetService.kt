package cc.miaooo.waves.base.service

import cc.miaooo.waves.base.dto.ConfirmUploadRequest
import cc.miaooo.waves.base.dto.MediaAssetResponse
import cc.miaooo.waves.base.dto.PresignUploadRequest
import cc.miaooo.waves.base.dto.PresignUploadResponse
import cc.miaooo.waves.base.dto.StorageRuntimeInfoResponse
import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetStatus
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.entity.MediaAsset
import cc.miaooo.waves.base.repository.MediaAssetRepository
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.AuthContextHolder
import cc.miaooo.waves.common.storage.ByteRange
import cc.miaooo.waves.common.storage.ObjectStorage
import cc.miaooo.waves.common.storage.ObjectStream
import cc.miaooo.waves.common.storage.StorageObjectNotFoundException
import cc.miaooo.waves.common.storage.StorageOperationException
import cc.miaooo.waves.common.storage.WavesStorageProperties
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class ResolvedAssetStream(
    val asset: MediaAsset,
    val stream: ObjectStream,
)

@Service
class MediaAssetService(
    private val repository: MediaAssetRepository,
    private val objectStorage: ObjectStorage,
    private val storageProperties: WavesStorageProperties,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun runtimeInfo(): StorageRuntimeInfoResponse = StorageRuntimeInfoResponse(
        provider = storageProperties.provider.trim().lowercase(),
        uploadMode = storageProperties.s3.uploadMode.trim().uppercase(),
        maxImageSizeBytes = storageProperties.maxImageSizeBytes,
        maxVideoSizeBytes = storageProperties.maxVideoSizeBytes,
        maxFileSizeBytes = storageProperties.maxFileSizeBytes,
        publicBaseUrlConfigured = storageProperties.s3.publicBaseUrl.isNotBlank(),
    )

    fun upload(
        originalName: String?,
        contentType: String?,
        sizeBytes: Long,
        inputStream: InputStream,
        bizScope: AssetBizScope = AssetBizScope.GENERAL,
        visibility: AssetVisibility = AssetVisibility.PUBLIC,
        tags: String = "",
        requestOrigin: String? = null,
    ): MediaAssetResponse {
        val validated = validateFileMeta(originalName, contentType, sizeBytes)
        val assetCode = generateAssetCode()
        val bucket = resolveBucket(visibility)
        val objectKey = generateObjectKey(visibility, bizScope, validated.ext)

        val digest = MessageDigest.getInstance("SHA-256")
        val digestStream = DigestInputStream(inputStream, digest)
        val storedMeta = try {
            objectStorage.putObject(bucket, objectKey, digestStream, sizeBytes, validated.contentType)
        } catch (ex: StorageOperationException) {
            throw BusinessException(BusinessException.ASSET_STORAGE_ERROR, "文件上传存储失败: ${ex.message}", ex)
        }

        val entity = MediaAsset().apply {
            this.assetCode = assetCode
            this.originalName = validated.safeOriginalName
            this.assetType = validated.assetType
            this.bizScope = bizScope
            this.visibility = visibility
            this.status = AssetStatus.ACTIVE
            this.storageProvider = objectStorage.providerName()
            this.bucket = bucket
            this.objectKey = objectKey
            this.contentType = validated.contentType
            this.sizeBytes = if (storedMeta.contentLength > 0L) storedMeta.contentLength else sizeBytes
            this.sha256 = toHex(digest.digest())
            this.tags = tags.trim().take(512)
            this.createdBy = AuthContextHolder.currentUserCode() ?: "system"
        }
        val saved = repository.save(entity)
        return toResponse(saved, requestOrigin)
    }

    fun presignUpload(request: PresignUploadRequest): PresignUploadResponse {
        if (!storageProperties.isS3()) {
            throw BusinessException(
                BusinessException.ASSET_PRESIGN_UNSUPPORTED,
                "当前存储驱动为 ${storageProperties.provider}，不支持预签名直传，请使用流式上传接口",
            )
        }
        val validated = validateFileMeta(request.fileName, request.contentType, request.sizeBytes)
        val assetCode = generateAssetCode()
        val bucket = resolveBucket(request.visibility)
        val objectKey = generateObjectKey(request.visibility, request.bizScope, validated.ext)

        val presigned = try {
            objectStorage.presignPut(
                bucket = bucket,
                key = objectKey,
                contentType = validated.contentType,
                expirySeconds = storageProperties.s3.presignExpirySeconds,
            )
        } catch (ex: Exception) {
            throw BusinessException(BusinessException.ASSET_STORAGE_ERROR, "生成预签名上传地址失败: ${ex.message}", ex)
        }

        val entity = MediaAsset().apply {
            this.assetCode = assetCode
            this.originalName = validated.safeOriginalName
            this.assetType = validated.assetType
            this.bizScope = request.bizScope
            this.visibility = request.visibility
            this.status = AssetStatus.PENDING
            this.storageProvider = objectStorage.providerName()
            this.bucket = bucket
            this.objectKey = objectKey
            this.contentType = validated.contentType
            this.sizeBytes = request.sizeBytes
            this.tags = request.tags.trim().take(512)
            this.createdBy = AuthContextHolder.currentUserCode() ?: "system"
        }
        repository.save(entity)

        return PresignUploadResponse(
            assetCode = assetCode,
            uploadUrl = presigned.url,
            method = presigned.method,
            headers = presigned.headers,
            expiresAtEpochSeconds = presigned.expiresAtEpochSeconds,
        )
    }

    fun confirmUpload(request: ConfirmUploadRequest, requestOrigin: String? = null): MediaAssetResponse {
        val asset = repository.findByAssetCode(request.assetCode.trim())
            ?: throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材不存在: ${request.assetCode}")
        if (asset.deletedAt != null || asset.status == AssetStatus.DELETED) {
            throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材已删除: ${request.assetCode}")
        }
        val head = try {
            objectStorage.headObject(asset.bucket, asset.objectKey)
        } catch (ex: StorageOperationException) {
            throw BusinessException(BusinessException.ASSET_STORAGE_ERROR, "校验存储对象失败: ${ex.message}", ex)
        } ?: throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "存储对象尚未上传完成: ${request.assetCode}")

        asset.status = AssetStatus.ACTIVE
        if (head.contentLength > 0L) {
            asset.sizeBytes = head.contentLength
        }
        if (!request.sha256.isNullOrBlank()) {
            asset.sha256 = request.sha256.trim().lowercase().take(64)
        }
        val saved = repository.save(asset)
        return toResponse(saved, requestOrigin)
    }

    fun list(
        assetType: AssetType?,
        bizScope: AssetBizScope?,
        visibility: AssetVisibility?,
        keyword: String?,
        pageable: Pageable,
        requestOrigin: String? = null,
    ): PageResponse<MediaAssetResponse> {
        val page = repository.search(assetType, bizScope, visibility, keyword, pageable)
        return PageResponse(
            content = page.content.map { toResponse(it, requestOrigin) },
            total = page.totalElements,
            page = page.number,
            size = page.size,
        )
    }

    fun getByCode(assetCode: String, requestOrigin: String? = null): MediaAssetResponse {
        val asset = requireActiveAsset(assetCode)
        return toResponse(asset, requestOrigin)
    }

    fun deleteByCode(assetCode: String) {
        val asset = repository.findByAssetCode(assetCode.trim())
            ?: throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材不存在: $assetCode")
        if (asset.deletedAt != null || asset.status == AssetStatus.DELETED) {
            return
        }
        asset.status = AssetStatus.DELETED
        asset.deletedAt = LocalDateTime.now()
        repository.save(asset)

        runCatching { objectStorage.deleteObject(asset.bucket, asset.objectKey) }
            .onFailure { ex ->
                log.warn("failed to delete underlying storage object {}/{}: {}", asset.bucket, asset.objectKey, ex.message)
            }
    }

    fun openPublicStream(assetCode: String, range: ByteRange? = null): ResolvedAssetStream {
        val asset = requireActiveAsset(assetCode)
        if (asset.visibility != AssetVisibility.PUBLIC) {
            throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材不存在: $assetCode")
        }
        return openStream(asset, range)
    }

    fun openDownloadStream(assetCode: String, range: ByteRange? = null): ResolvedAssetStream {
        val asset = requireActiveAsset(assetCode)
        return openStream(asset, range)
    }

    private fun openStream(asset: MediaAsset, range: ByteRange?): ResolvedAssetStream = try {
        val stream = objectStorage.getObject(asset.bucket, asset.objectKey, range)
        ResolvedAssetStream(asset, stream)
    } catch (_: StorageObjectNotFoundException) {
        throw BusinessException(BusinessException.ASSET_NOT_FOUND, "底层存储文件不存在: ${asset.assetCode}")
    } catch (ex: StorageOperationException) {
        throw BusinessException(BusinessException.ASSET_STORAGE_ERROR, "读取存储文件失败: ${ex.message}", ex)
    }

    private fun requireActiveAsset(assetCode: String): MediaAsset {
        val asset = repository.findByAssetCode(assetCode.trim())
            ?: throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材不存在: $assetCode")
        if (asset.status != AssetStatus.ACTIVE || asset.deletedAt != null) {
            throw BusinessException(BusinessException.ASSET_NOT_FOUND, "素材不存在: $assetCode")
        }
        return asset
    }

    internal fun toResponse(asset: MediaAsset, requestOrigin: String?): MediaAssetResponse {
        val (accessPath, accessUrl) = resolveUrls(asset, requestOrigin)
        return MediaAssetResponse(
            id = asset.id ?: 0L,
            assetCode = asset.assetCode,
            originalName = asset.originalName,
            assetType = asset.assetType,
            bizScope = asset.bizScope,
            visibility = asset.visibility,
            storageProvider = asset.storageProvider,
            bucket = asset.bucket,
            objectKey = asset.objectKey,
            contentType = asset.contentType,
            sizeBytes = asset.sizeBytes,
            sha256 = asset.sha256,
            tags = asset.tags,
            createdBy = asset.createdBy,
            createdAt = asset.createdAt,
            accessPath = accessPath,
            accessUrl = accessUrl,
            updatedAt = asset.updatedAt,
        )
    }

    internal fun resolveUrls(asset: MediaAsset, requestOrigin: String?): Pair<String, String> {
        val publicBaseUrl = storageProperties.s3.publicBaseUrl.trim().trimEnd('/')
        val nginxProxyPrefix = storageProperties.s3.nginxProxyPrefix.trim().trimEnd('/')
        val isS3Asset = asset.storageProvider.equals("s3", ignoreCase = true)

        val accessPath = when {
            asset.visibility == AssetVisibility.PRIVATE -> "/api/base/assets/${asset.assetCode}/download"
            publicBaseUrl.isNotEmpty() && isS3Asset -> "$publicBaseUrl/${asset.objectKey.trimStart('/')}"
            nginxProxyPrefix.isNotEmpty() && isS3Asset -> {
                val normalizedPrefix = if (nginxProxyPrefix.startsWith("/")) nginxProxyPrefix else "/$nginxProxyPrefix"
                "$normalizedPrefix/${asset.objectKey.trimStart('/')}"
            }
            else -> "/api/base/assets/public/${asset.assetCode}"
        }

        val accessUrl = when {
            accessPath.startsWith("http://", ignoreCase = true) ||
                accessPath.startsWith("https://", ignoreCase = true) -> accessPath
            !requestOrigin.isNullOrBlank() -> "${requestOrigin.trimEnd('/')}$accessPath"
            else -> accessPath
        }
        return accessPath to accessUrl
    }

    private fun resolveBucket(visibility: AssetVisibility): String =
        if (visibility == AssetVisibility.PUBLIC) {
            storageProperties.s3.publicBucket.ifBlank { "waves-public" }
        } else {
            storageProperties.s3.privateBucket.ifBlank { "waves-private" }
        }

    private data class ValidatedFile(
        val safeOriginalName: String,
        val ext: String,
        val contentType: String,
        val assetType: AssetType,
    )

    private fun validateFileMeta(originalName: String?, rawContentType: String?, sizeBytes: Long): ValidatedFile {
        val safeName = (originalName ?: "").replace('\\', '/').substringAfterLast('/').trim()
        if (safeName.isEmpty()) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "文件名不能为空")
        }
        if (sizeBytes <= 0L) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "文件内容不能为空")
        }

        val ext = safeName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext.isEmpty() || ext in FORBIDDEN_EXTENSIONS) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "不支持的文件扩展名: .$ext")
        }

        val spec = ALLOWED_EXTENSIONS[ext]
            ?: throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "不支持的文件格式: .$ext")

        val normalizedMime = rawContentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (normalizedMime in FORBIDDEN_MIME_TYPES) {
            throw BusinessException(BusinessException.ASSET_UPLOAD_INVALID, "出于安全考虑禁止上传该 MIME 类型: $normalizedMime")
        }
        if (normalizedMime.isNotEmpty() &&
            normalizedMime != "application/octet-stream" &&
            normalizedMime !in spec.allowedMimes
        ) {
            throw BusinessException(
                BusinessException.ASSET_UPLOAD_INVALID,
                "文件扩展名 .$ext 与 MIME 类型 $normalizedMime 不匹配",
            )
        }

        val maxBytes = when (spec.assetType) {
            AssetType.IMAGE -> storageProperties.maxImageSizeBytes
            AssetType.VIDEO -> storageProperties.maxVideoSizeBytes
            AssetType.FILE -> storageProperties.maxFileSizeBytes
        }
        if (sizeBytes > maxBytes) {
            throw BusinessException(
                BusinessException.ASSET_UPLOAD_INVALID,
                "${spec.assetType} 单文件大小超过上限（最大 ${maxBytes / (1024 * 1024)}MB）",
            )
        }

        val resolvedMime = if (normalizedMime.isNotEmpty() && normalizedMime in spec.allowedMimes) {
            normalizedMime
        } else {
            spec.defaultMime
        }

        return ValidatedFile(
            safeOriginalName = safeName.take(255),
            ext = ext,
            contentType = resolvedMime,
            assetType = spec.assetType,
        )
    }

    private fun generateAssetCode(): String {
        val date = LocalDate.now().format(DATE_CODE_FMT)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
        return "AST-$date-$suffix"
    }

    private fun generateObjectKey(visibility: AssetVisibility, bizScope: AssetBizScope, ext: String): String {
        val now = LocalDate.now()
        val year = now.year.toString()
        val month = now.monthValue.toString().padStart(2, '0')
        val uuid = UUID.randomUUID().toString().replace("-", "")
        return "${visibility.name.lowercase()}/${bizScope.name.lowercase()}/$year/$month/$uuid.$ext"
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private data class ExtensionSpec(
        val assetType: AssetType,
        val defaultMime: String,
        val allowedMimes: Set<String>,
    )

    companion object {
        private val DATE_CODE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

        private val FORBIDDEN_EXTENSIONS = setOf("svg", "html", "htm", "js", "mjs", "php", "exe", "sh")
        private val FORBIDDEN_MIME_TYPES = setOf("image/svg+xml", "text/html", "application/javascript", "text/javascript")

        private val ALLOWED_EXTENSIONS: Map<String, ExtensionSpec> = mapOf(
            // 图片
            "jpg" to ExtensionSpec(AssetType.IMAGE, "image/jpeg", setOf("image/jpeg", "image/jpg")),
            "jpeg" to ExtensionSpec(AssetType.IMAGE, "image/jpeg", setOf("image/jpeg", "image/jpg")),
            "png" to ExtensionSpec(AssetType.IMAGE, "image/png", setOf("image/png")),
            "webp" to ExtensionSpec(AssetType.IMAGE, "image/webp", setOf("image/webp")),
            "gif" to ExtensionSpec(AssetType.IMAGE, "image/gif", setOf("image/gif")),
            // 视频
            "mp4" to ExtensionSpec(AssetType.VIDEO, "video/mp4", setOf("video/mp4")),
            "webm" to ExtensionSpec(AssetType.VIDEO, "video/webm", setOf("video/webm")),
            "mov" to ExtensionSpec(AssetType.VIDEO, "video/quicktime", setOf("video/quicktime", "video/mp4")),
            // 通用文件
            "pdf" to ExtensionSpec(AssetType.FILE, "application/pdf", setOf("application/pdf")),
            "xlsx" to ExtensionSpec(
                AssetType.FILE,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                setOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            ),
            "xls" to ExtensionSpec(AssetType.FILE, "application/vnd.ms-excel", setOf("application/vnd.ms-excel")),
            "csv" to ExtensionSpec(AssetType.FILE, "text/csv", setOf("text/csv", "text/plain")),
            "docx" to ExtensionSpec(
                AssetType.FILE,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            ),
            "txt" to ExtensionSpec(AssetType.FILE, "text/plain", setOf("text/plain")),
            "zip" to ExtensionSpec(
                AssetType.FILE,
                "application/zip",
                setOf("application/zip", "application/x-zip-compressed"),
            ),
        )
    }
}
