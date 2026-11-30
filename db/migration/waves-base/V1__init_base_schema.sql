-- waves-base 服务初始化基线表结构（阶段 3 第 1 站）
-- 覆盖：数据字典（dict_type / dict_item）与平台多店铺主数据（shop）

CREATE TABLE dict_type (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(64)  NOT NULL,
    name        VARCHAR(128) NOT NULL,
    description VARCHAR(255) NOT NULL DEFAULT '',
    built_in    BOOLEAN      NOT NULL DEFAULT FALSE,
    status      INT          NOT NULL DEFAULT 1,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_dict_type_code UNIQUE (code)
);

CREATE TABLE dict_item (
    id             BIGSERIAL PRIMARY KEY,
    dict_type_code VARCHAR(64)  NOT NULL,
    item_code      VARCHAR(64)  NOT NULL,
    item_label     VARCHAR(128) NOT NULL,
    sort_order     INT          NOT NULL DEFAULT 0,
    extra_json     TEXT,
    status         INT          NOT NULL DEFAULT 1,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_dict_item_type_code UNIQUE (dict_type_code, item_code)
);

CREATE INDEX idx_dict_item_type_status ON dict_item (dict_type_code, status);

CREATE TABLE shop (
    id                   BIGSERIAL PRIMARY KEY,
    shop_code            VARCHAR(64)  NOT NULL,
    shop_name            VARCHAR(128) NOT NULL,
    sales_platform       VARCHAR(32)  NOT NULL,
    country_code         VARCHAR(2),
    status               INT          NOT NULL DEFAULT 1,
    platform_config_json TEXT,
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_shop_code UNIQUE (shop_code)
);

CREATE INDEX idx_shop_platform_status ON shop (sales_platform, status);
