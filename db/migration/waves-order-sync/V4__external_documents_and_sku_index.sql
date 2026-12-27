-- waves-order-sync 第三方原始文档留存（PostgreSQL JSONB）与 SKU 库存上报元数据索引（阶段 3 第 5 站 2/5）

CREATE TABLE external_order_document (
    id                  BIGSERIAL     PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    adapter_name        VARCHAR(64)   NOT NULL,
    external_order_id   VARCHAR(128)  NOT NULL,
    external_created_at TIMESTAMP     NULL,
    external_updated_at TIMESTAMP     NULL,
    status_hint         VARCHAR(64)   NULL,
    payment_status_hint VARCHAR(64)   NULL,
    raw_payload         JSONB         NOT NULL,
    payload_hash        VARCHAR(64)   NOT NULL,
    projection_status   VARCHAR(32)   NOT NULL DEFAULT 'RAW_SAVED',
    mapper_version      INT           NOT NULL DEFAULT 1,
    mapped_order_code   VARCHAR(128)  NULL,
    target_event_id     VARCHAR(128)  NULL,
    replay_count        INT           NOT NULL DEFAULT 0,
    last_replayed_at    TIMESTAMP     NULL,
    last_error          TEXT          NULL,
    first_fetched_at    TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_fetched_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_ext_order_doc_shop_ext_id UNIQUE (shop_code, external_order_id)
);

CREATE INDEX idx_ext_order_doc_status_time
    ON external_order_document (shop_code, projection_status, last_fetched_at DESC);
CREATE INDEX idx_ext_order_doc_payload_gin
    ON external_order_document USING GIN (raw_payload jsonb_path_ops);

CREATE TABLE external_product_document (
    id                  BIGSERIAL     PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    adapter_name        VARCHAR(64)   NOT NULL,
    external_product_id VARCHAR(128)  NOT NULL,
    external_updated_at TIMESTAMP     NULL,
    status_hint         VARCHAR(64)   NULL,
    raw_payload         JSONB         NOT NULL,
    payload_hash        VARCHAR(64)   NOT NULL,
    projection_status   VARCHAR(32)   NOT NULL DEFAULT 'RAW_SAVED',
    mapper_version      INT           NOT NULL DEFAULT 1,
    mapped_sku_count    INT           NOT NULL DEFAULT 0,
    replay_count        INT           NOT NULL DEFAULT 0,
    last_replayed_at    TIMESTAMP     NULL,
    last_error          TEXT          NULL,
    first_fetched_at    TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_fetched_at     TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_ext_product_doc_shop_ext_id UNIQUE (shop_code, external_product_id)
);

CREATE INDEX idx_ext_product_doc_status_time
    ON external_product_document (shop_code, projection_status, last_fetched_at DESC);
CREATE INDEX idx_ext_product_doc_payload_gin
    ON external_product_document USING GIN (raw_payload jsonb_path_ops);

CREATE TABLE external_product_sku_index (
    id                  BIGSERIAL     PRIMARY KEY,
    shop_code           VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    platform_sku        VARCHAR(255)  NOT NULL,
    external_product_id VARCHAR(128)  NOT NULL,
    external_variant_id VARCHAR(128)  NOT NULL,
    inventory_sync_meta JSONB         NOT NULL DEFAULT '{}'::jsonb,
    source_document_id  BIGINT        NULL,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_ext_product_sku_idx_shop_sku UNIQUE (shop_code, platform_sku)
);

CREATE INDEX idx_ext_product_sku_idx_meta_gin
    ON external_product_sku_index USING GIN (inventory_sync_meta jsonb_path_ops);
