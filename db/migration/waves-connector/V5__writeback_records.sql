-- 阶段 3 第 5 站（4/5）：物流跟踪号回写台账 + 取消订单回写台账

CREATE TABLE IF NOT EXISTS fulfillment_writeback_record (
    id                      BIGSERIAL PRIMARY KEY,
    package_code            VARCHAR(64)   NOT NULL,
    sales_order_code        VARCHAR(128)  NOT NULL,
    platform_order_no       VARCHAR(128)  NOT NULL,
    fulfillment_order_code  VARCHAR(64)   NOT NULL,
    shipment_code           VARCHAR(64)   NOT NULL,
    channel_code            VARCHAR(64)   NOT NULL,
    tracking_no             VARCHAR(128)  NOT NULL,
    shop_code               VARCHAR(64)   NOT NULL,
    sales_platform          VARCHAR(32)   NOT NULL,
    items_json              TEXT          NOT NULL DEFAULT '[]',
    status                  VARCHAR(32)   NOT NULL,
    adapter_name            VARCHAR(64)   NOT NULL,
    external_fulfillment_id VARCHAR(128),
    external_shipment_id    VARCHAR(128),
    retry_count             INT           NOT NULL DEFAULT 0,
    last_error              TEXT,
    last_attempted_at       TIMESTAMP,
    created_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_fulfillment_wb_package_code UNIQUE (package_code)
);

CREATE INDEX IF NOT EXISTS idx_fulfillment_wb_status
    ON fulfillment_writeback_record (status, updated_at DESC);
CREATE INDEX IF NOT EXISTS idx_fulfillment_wb_sales_order
    ON fulfillment_writeback_record (sales_order_code);

CREATE TABLE IF NOT EXISTS order_cancel_writeback_record (
    id                BIGSERIAL PRIMARY KEY,
    sales_order_code  VARCHAR(128)  NOT NULL,
    platform_order_no VARCHAR(128)  NOT NULL,
    shop_code         VARCHAR(64)   NOT NULL,
    sales_platform    VARCHAR(32)   NOT NULL,
    reason            VARCHAR(512),
    status            VARCHAR(32)   NOT NULL,
    adapter_name      VARCHAR(64)   NOT NULL,
    retry_count       INT           NOT NULL DEFAULT 0,
    last_error        TEXT,
    last_attempted_at TIMESTAMP,
    created_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_order_cancel_wb_sales_order_code UNIQUE (sales_order_code)
);

CREATE INDEX IF NOT EXISTS idx_order_cancel_wb_status
    ON order_cancel_writeback_record (status, updated_at DESC);
