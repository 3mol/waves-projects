package cc.miaooo.waves.base.entity

import cc.miaooo.waves.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import jakarta.persistence.Version
import java.time.LocalDateTime

enum class AssetType {
    IMAGE,
    VIDEO,
    FILE,
}

enum class AssetVisibility {
    PUBLIC,
    PRIVATE,
}

enum class AssetBizScope {
    GOODS,
    GENERAL,
    TASK,
}

enum class AssetStatus {
    PENDING,
    ACTIVE,
    DELETED,
}

/**
 * 素材资产元数据（V6__media_asset.sql）。
 *
 * 数据库仅保存相对 [objectKey] 与 [bucket]，不固化 IP/域名/Endpoint，
 * 支持本机 `local`、`local-k8s` RustFS 以及未来任意 S3 协议对象存储零刷库平滑切换。
 */
@Entity
@Table(
    name = "media_asset",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_media_asset_code", columnNames = ["asset_code"]),
        UniqueConstraint(name = "uk_media_asset_object", columnNames = ["bucket", "object_key"]),
    ],
    indexes = [
        Index(name = "idx_media_asset_lookup", columnList = "biz_scope, asset_type, visibility, status, created_at DESC"),
        Index(name = "idx_media_asset_sha256", columnList = "sha256"),
    ],
)
class MediaAsset : BaseEntity() {

    @Column(name = "asset_code", nullable = false, length = 64)
    var assetCode: String = ""

    @Column(name = "original_name", nullable = false, length = 255)
    var originalName: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_type", nullable = false, length = 16)
    var assetType: AssetType = AssetType.FILE

    @Enumerated(EnumType.STRING)
    @Column(name = "biz_scope", nullable = false, length = 32)
    var bizScope: AssetBizScope = AssetBizScope.GENERAL

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 16)
    var visibility: AssetVisibility = AssetVisibility.PUBLIC

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: AssetStatus = AssetStatus.ACTIVE

    @Column(name = "storage_provider", nullable = false, length = 16)
    var storageProvider: String = "local"

    @Column(name = "bucket", nullable = false, length = 128)
    var bucket: String = ""

    @Column(name = "object_key", nullable = false, length = 512)
    var objectKey: String = ""

    @Column(name = "content_type", nullable = false, length = 128)
    var contentType: String = "application/octet-stream"

    @Column(name = "size_bytes", nullable = false)
    var sizeBytes: Long = 0L

    @Column(name = "sha256", length = 64)
    var sha256: String? = null

    @Column(name = "tags", nullable = false, length = 512)
    var tags: String = ""

    @Column(name = "created_by", nullable = false, length = 64)
    var createdBy: String = "system"

    @Column(name = "deleted_at")
    var deletedAt: LocalDateTime? = null

    @Version
    @Column(name = "version", nullable = false)
    var version: Long = 0L
}
