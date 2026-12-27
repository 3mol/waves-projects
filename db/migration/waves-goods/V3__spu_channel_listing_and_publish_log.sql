-- 阶段 3 第 6 站（1/3）：SPU × 店铺级渠道刊登单与刊登步骤日志（存量 spu / sku / goods 表零改动）

CREATE TABLE IF NOT EXISTS spu_channel_listing (
    id                      BIGSERIAL PRIMARY KEY,
    spu_code                VARCHAR(128)  NOT NULL,
    shop_code               VARCHAR(64)   NOT NULL,
    sales_platform          VARCHAR(32)   NOT NULL,
    publish_status          VARCHAR(32)   NOT NULL DEFAULT 'DRAFT',
    target_status           VARCHAR(32)   NOT NULL DEFAULT 'published',
    title                   VARCHAR(255)  NOT NULL,
    subtitle                VARCHAR(255),
    handle                  VARCHAR(255)  NOT NULL,
    description             TEXT          NOT NULL DEFAULT '',
    thumbnail_url           TEXT,
    images_json             JSONB         NOT NULL DEFAULT '[]'::jsonb,
    options_json            JSONB         NOT NULL DEFAULT '[]'::jsonb,
    channel_config_json     JSONB         NOT NULL DEFAULT '{}'::jsonb,
    variants_json           JSONB         NOT NULL DEFAULT '[]'::jsonb,
    external_product_id     VARCHAR(128),
    last_publish_request_id VARCHAR(128),
    last_error_code         VARCHAR(64),
    last_error_message      TEXT,
    last_published_at       TIMESTAMP,
    created_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_spu_channel_listing_spu_shop UNIQUE (spu_code, shop_code)
);

CREATE INDEX IF NOT EXISTS idx_spu_channel_listing_status
    ON spu_channel_listing (shop_code, publish_status, updated_at DESC);

CREATE TABLE IF NOT EXISTS spu_publish_log (
    id                    BIGSERIAL PRIMARY KEY,
    listing_id            BIGINT        NOT NULL REFERENCES spu_channel_listing (id) ON DELETE CASCADE,
    publish_request_id    VARCHAR(128)  NOT NULL,
    action                VARCHAR(32)   NOT NULL,
    status                VARCHAR(32)   NOT NULL,
    error_code            VARCHAR(64),
    error_summary         TEXT,
    step_logs_json        JSONB         NOT NULL DEFAULT '[]'::jsonb,
    request_snapshot_json JSONB         NOT NULL DEFAULT '{}'::jsonb,
    operator_name         VARCHAR(128),
    started_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    finished_at           TIMESTAMP,
    created_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_spu_publish_log_request_id UNIQUE (publish_request_id)
);

CREATE INDEX IF NOT EXISTS idx_spu_publish_log_listing
    ON spu_publish_log (listing_id, started_at DESC);
