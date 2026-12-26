-- waves-order-sync 外部平台订单拉取游标持久化表（支持断点续拉与重启恢复）
CREATE TABLE order_sync_cursor (
    id                BIGSERIAL PRIMARY KEY,
    adapter_key       VARCHAR(64)   NOT NULL,
    sales_platform    VARCHAR(32)   NOT NULL,
    shop_code         VARCHAR(64)   NOT NULL,
    cursor_timestamp  VARCHAR(64)   NULL,
    last_order_id     VARCHAR(128)  NULL,
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_order_sync_cursor_adapter_key UNIQUE (adapter_key)
);
