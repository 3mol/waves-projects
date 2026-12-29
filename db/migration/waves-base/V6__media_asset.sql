-- 轻量级对象存储与素材中心：素材资产元数据表（仅存相对 object_key，不写死 IP/域名/Endpoint）
-- 兼容 PostgreSQL 16 与 H2（@DataJpaTest），使用标准索引；created_at/updated_at/deleted_at 统一 TIMESTAMP 对齐 BaseEntity.LocalDateTime

CREATE TABLE media_asset (
    id               BIGSERIAL    PRIMARY KEY,
    asset_code       VARCHAR(64)  NOT NULL,
    original_name    VARCHAR(255) NOT NULL,
    asset_type       VARCHAR(16)  NOT NULL,
    biz_scope        VARCHAR(32)  NOT NULL DEFAULT 'GENERAL',
    visibility       VARCHAR(16)  NOT NULL DEFAULT 'PUBLIC',
    status           VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    storage_provider VARCHAR(16)  NOT NULL,
    bucket           VARCHAR(128) NOT NULL,
    object_key       VARCHAR(512) NOT NULL,
    content_type     VARCHAR(128) NOT NULL,
    size_bytes       BIGINT       NOT NULL,
    sha256           VARCHAR(64),
    tags             VARCHAR(512) NOT NULL DEFAULT '',
    created_by       VARCHAR(64)  NOT NULL DEFAULT 'system',
    deleted_at       TIMESTAMP,
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX uk_media_asset_code
    ON media_asset (asset_code);

CREATE UNIQUE INDEX uk_media_asset_object
    ON media_asset (bucket, object_key);

CREATE INDEX idx_media_asset_lookup
    ON media_asset (biz_scope, asset_type, visibility, status, created_at DESC);

CREATE INDEX idx_media_asset_sha256
    ON media_asset (sha256);
