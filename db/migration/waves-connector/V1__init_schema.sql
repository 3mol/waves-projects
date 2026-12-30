-- waves-order-sync 平台可售数量上报状态机与回执流水台账（阶段 3 第 2 站 4/5）

CREATE TABLE inventory_report_state (
    id                        BIGSERIAL PRIMARY KEY,
    shop_code                 VARCHAR(64)   NOT NULL,
    platform_sku              VARCHAR(255)  NOT NULL,
    sales_platform            VARCHAR(32)   NOT NULL,
    sku_code                  VARCHAR(64)   NOT NULL,
    last_applied_version      BIGINT        NOT NULL DEFAULT 0,
    last_reported_qty         INT           NULL,
    last_status               VARCHAR(32)   NOT NULL,
    last_external_request_id  VARCHAR(128)  NULL,
    last_error                TEXT          NULL,
    last_reported_at          TIMESTAMP     NULL,
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at                TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_inv_report_state_shop_psku UNIQUE (shop_code, platform_sku)
);

CREATE TABLE inventory_report_record (
    id                  BIGSERIAL PRIMARY KEY,
    report_request_id   VARCHAR(64)   NOT NULL,
    shop_code           VARCHAR(64)   NOT NULL,
    platform_sku        VARCHAR(255)  NOT NULL,
    sku_code            VARCHAR(64)   NOT NULL,
    sales_platform      VARCHAR(32)   NOT NULL,
    sellable_qty        INT           NOT NULL,
    report_version      BIGINT        NOT NULL,
    force_report        BOOLEAN       NOT NULL DEFAULT FALSE,
    status              VARCHAR(32)   NOT NULL,
    adapter_name        VARCHAR(64)   NOT NULL,
    external_request_id VARCHAR(128)  NULL,
    response_message    TEXT          NULL,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_inv_report_record_req_id UNIQUE (report_request_id)
);

CREATE INDEX idx_report_record_shop_sku ON inventory_report_record (shop_code, platform_sku, created_at DESC);
CREATE INDEX idx_report_record_status ON inventory_report_record (status);
