-- 阶段 3 第 6 站（2/3）：SPU 商品刊登回写台账

CREATE TABLE IF NOT EXISTS product_publish_record (
    id                    BIGSERIAL PRIMARY KEY,
    publish_request_id    VARCHAR(128)  NOT NULL,
    listing_id            BIGINT        NOT NULL,
    spu_code              VARCHAR(128)  NOT NULL,
    shop_code             VARCHAR(64)   NOT NULL,
    sales_platform        VARCHAR(32)   NOT NULL,
    action                VARCHAR(32)   NOT NULL,
    status                VARCHAR(32)   NOT NULL,
    adapter_name          VARCHAR(64)   NOT NULL,
    external_product_id   VARCHAR(128),
    error_code            VARCHAR(64),
    last_error            TEXT,
    step_logs_json        JSONB         NOT NULL DEFAULT '[]'::jsonb,
    request_snapshot_json JSONB         NOT NULL DEFAULT '{}'::jsonb,
    retry_count           INT           NOT NULL DEFAULT 0,
    last_attempted_at     TIMESTAMP,
    created_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_product_publish_req_id UNIQUE (publish_request_id)
);

CREATE INDEX IF NOT EXISTS idx_product_publish_status
    ON product_publish_record (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_product_publish_spu_shop
    ON product_publish_record (shop_code, spu_code);
