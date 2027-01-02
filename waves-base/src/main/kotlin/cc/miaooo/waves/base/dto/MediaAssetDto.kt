package cc.miaooo.waves.base.dto

import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import java.time.LocalDateTime

data class MediaAssetResponse(
    val id: Long,
    val assetCode: String,
    val originalName: String,
    val assetType: AssetType,
    val bizScope: AssetBizScope,
    val visibility: AssetVisibility,
    val storageProvider: String,
    val bucket: String,
    val objectKey: String,
    val contentType: String,
    val sizeBytes: Long,
    val sha256: String?,
    val tags: String,
    val createdBy: String,
    val createdAt: LocalDateTime,
    val accessPath: String,
    val accessUrl: String,
    val updatedAt: LocalDateTime = createdAt,
)

data class PresignUploadRequest(
    val fileName: String,
    val contentType: String,
    val sizeBytes: Long,
    val bizScope: AssetBizScope = AssetBizScope.GENERAL,
    val visibility: AssetVisibility = AssetVisibility.PUBLIC,
    val tags: String = "",
)

data class PresignUploadResponse(
    val assetCode: String,
    val uploadUrl: String,
    val method: String,
    val headers: Map<String, String>,
    val expiresAtEpochSeconds: Long,
)

data class ConfirmUploadRequest(
    val assetCode: String,
    val sha256: String? = null,
)

data class StorageRuntimeInfoResponse(
    val provider: String,
    val uploadMode: String,
    val maxImageSizeBytes: Long,
    val maxVideoSizeBytes: Long,
    val maxFileSizeBytes: Long,
    val publicBaseUrlConfigured: Boolean,
)
