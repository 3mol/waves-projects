-- 店铺多态凭证本地只读镜像（消费 waves-base 发布的 ShopSecretConfigChanged 维护，保持 100% Kafka 异步解耦）
CREATE TABLE IF NOT EXISTS local_shop_secret_config (
    id                 BIGSERIAL PRIMARY KEY,
    shop_code          VARCHAR(64)  NOT NULL,
    shop_name          VARCHAR(128) NOT NULL,
    sales_platform     VARCHAR(32)  NOT NULL,
    status             INT          NOT NULL DEFAULT 1,
    authorized         BOOLEAN      NOT NULL DEFAULT FALSE,
    secret_config_json TEXT,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_local_shop_secret_shop_code UNIQUE (shop_code)
);

CREATE INDEX IF NOT EXISTS idx_local_shop_secret_platform_auth
    ON local_shop_secret_config (sales_platform, status, authorized);
