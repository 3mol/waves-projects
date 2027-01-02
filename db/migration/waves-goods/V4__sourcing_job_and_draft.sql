-- 1688 平台 SKU 采集（Apify scrapewise/alibaba-1688-scraper）：
-- 采集任务与货源草稿箱（存量 spu / sku / goods / attribute_def / category 表零改动；
-- 图片直接复用 waves-base 素材中心 /api/base/assets + RustFS 存储）

CREATE TABLE IF NOT EXISTS sourcing_job (
    id                   BIGSERIAL      PRIMARY KEY,
    job_code             VARCHAR(64)    NOT NULL,
    source_platform      VARCHAR(32)    NOT NULL DEFAULT '1688',
    provider             VARCHAR(32)    NOT NULL,
    trigger_mode         VARCHAR(32)    NOT NULL DEFAULT 'OFFER_URLS',
    status               VARCHAR(32)    NOT NULL DEFAULT 'PENDING',
    external_run_id      VARCHAR(128),
    external_dataset_id  VARCHAR(128),
    request_payload_json JSONB          NOT NULL DEFAULT '{}'::jsonb,
    result_summary_json  JSONB          NOT NULL DEFAULT '{}'::jsonb,
    total_requested      INT            NOT NULL DEFAULT 0,
    succeeded_count      INT            NOT NULL DEFAULT 0,
    failed_count         INT            NOT NULL DEFAULT 0,
    estimated_cost_usd   NUMERIC(10, 4) NOT NULL DEFAULT 0,
    error_message        TEXT,
    operator_name        VARCHAR(128),
    started_at           TIMESTAMP,
    finished_at          TIMESTAMP,
    created_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_sourcing_job_code UNIQUE (job_code)
);

CREATE INDEX IF NOT EXISTS idx_sourcing_job_status_updated
    ON sourcing_job (status, updated_at DESC);

CREATE TABLE IF NOT EXISTS sourcing_draft (
    id                      BIGSERIAL      PRIMARY KEY,
    draft_code              VARCHAR(64)    NOT NULL,
    latest_job_code         VARCHAR(64),
    media_collection_name   VARCHAR(255),
    media_assets_json       JSONB          NOT NULL DEFAULT '[]'::jsonb,
    source_platform         VARCHAR(32)    NOT NULL DEFAULT '1688',
    source_offer_id         VARCHAR(64)    NOT NULL,
    source_url              TEXT           NOT NULL DEFAULT '',
    draft_status            VARCHAR(32)    NOT NULL DEFAULT 'DRAFT',
    title                   VARCHAR(512)   NOT NULL DEFAULT '',
    title_translated        VARCHAR(512),
    description             TEXT           NOT NULL DEFAULT '',
    brand                   VARCHAR(128)   NOT NULL DEFAULT '',
    target_category_code    VARCHAR(64)    NOT NULL DEFAULT '',
    target_spu_code         VARCHAR(128)   NOT NULL DEFAULT '',
    thumbnail_url           TEXT,
    images_json             JSONB          NOT NULL DEFAULT '[]'::jsonb,
    detail_images_json      JSONB          NOT NULL DEFAULT '[]'::jsonb,
    currency                VARCHAR(16)    NOT NULL DEFAULT 'CNY',
    price_type              VARCHAR(32),
    price_min               NUMERIC(19, 4),
    price_max               NUMERIC(19, 4),
    min_order_quantity      INT,
    unit_weight_kg          NUMERIC(12, 4),
    shipping_fee_cny        NUMERIC(19, 4),
    dropshipping_supported  BOOLEAN,
    price_tiers_json        JSONB          NOT NULL DEFAULT '[]'::jsonb,
    supplier_json           JSONB          NOT NULL DEFAULT '{}'::jsonb,
    attributes_json         JSONB          NOT NULL DEFAULT '[]'::jsonb,
    variant_options_json    JSONB          NOT NULL DEFAULT '[]'::jsonb,
    spec_mappings_json      JSONB          NOT NULL DEFAULT '[]'::jsonb,
    sku_drafts_json         JSONB          NOT NULL DEFAULT '[]'::jsonb,
    raw_payload_json        JSONB          NOT NULL DEFAULT '{}'::jsonb,
    imported_spu_code       VARCHAR(128),
    imported_sku_codes_json JSONB          NOT NULL DEFAULT '[]'::jsonb,
    imported_at             TIMESTAMP,
    created_at              TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP      NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_sourcing_draft_code UNIQUE (draft_code),
    CONSTRAINT uk_sourcing_draft_platform_offer UNIQUE (source_platform, source_offer_id)
);

CREATE INDEX IF NOT EXISTS idx_sourcing_draft_status_updated
    ON sourcing_draft (draft_status, updated_at DESC);

CREATE INDEX IF NOT EXISTS idx_sourcing_draft_latest_job
    ON sourcing_draft (latest_job_code);
