-- waves-goods V1 初始 schema。
-- 6 个聚合表 + 多个 ElementCollection 子表（List<String> / List<Embeddable>）。

-- ========== category ==========
CREATE TABLE category (
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(255) NOT NULL,
    name         VARCHAR(255) NOT NULL,
    created_at   TIMESTAMP NOT NULL,
    updated_at   TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_category_code ON category (code);

-- ========== attribute_def ==========
CREATE TABLE attribute_def (
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(255) NOT NULL,
    name         VARCHAR(255) NOT NULL,
    value_type   VARCHAR(32) NOT NULL,
    unit         VARCHAR(255) NOT NULL,
    created_at   TIMESTAMP NOT NULL,
    updated_at   TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_attribute_def_code ON attribute_def (code);

CREATE TABLE attribute_def_option (
    attribute_def_id BIGINT NOT NULL,
    option_value     VARCHAR(255),
    FOREIGN KEY (attribute_def_id) REFERENCES attribute_def (id) ON DELETE CASCADE
);

-- ========== attribute_group ==========
CREATE TABLE attribute_group (
    id           BIGSERIAL PRIMARY KEY,
    group_code   VARCHAR(255) NOT NULL,
    name         VARCHAR(255) NOT NULL,
    created_at   TIMESTAMP NOT NULL,
    updated_at   TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_attribute_group_group_code ON attribute_group (group_code);

CREATE TABLE attribute_group_item (
    attribute_group_id BIGINT NOT NULL,
    attribute_code     VARCHAR(255) NOT NULL,
    is_required        BOOLEAN NOT NULL,
    FOREIGN KEY (attribute_group_id) REFERENCES attribute_group (id) ON DELETE CASCADE
);

-- ========== spu ==========
CREATE TABLE spu (
    id            BIGSERIAL PRIMARY KEY,
    spu_code      VARCHAR(255) NOT NULL,
    name          VARCHAR(255) NOT NULL,
    description   TEXT,
    category_code VARCHAR(255) NOT NULL,
    brand         VARCHAR(255) NOT NULL,
    images        TEXT,
    status        INTEGER NOT NULL,
    created_at    TIMESTAMP NOT NULL,
    updated_at    TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_spu_spu_code ON spu (spu_code);

CREATE TABLE spu_attribute_group_code (
    spu_id      BIGINT NOT NULL,
    group_code  VARCHAR(255),
    FOREIGN KEY (spu_id) REFERENCES spu (id) ON DELETE CASCADE
);

CREATE TABLE spu_extra_attribute_code (
    spu_id          BIGINT NOT NULL,
    attribute_code  VARCHAR(255),
    FOREIGN KEY (spu_id) REFERENCES spu (id) ON DELETE CASCADE
);

-- ========== sku ==========
CREATE TABLE sku (
    id          BIGSERIAL PRIMARY KEY,
    spu_code    VARCHAR(255) NOT NULL,
    sku_code    VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    type        VARCHAR(32) NOT NULL,
    price       NUMERIC(19, 4) NOT NULL,
    status      INTEGER NOT NULL,
    created_at  TIMESTAMP NOT NULL,
    updated_at  TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_sku_sku_code ON sku (sku_code);
CREATE INDEX idx_sku_spu_code ON sku (spu_code);

CREATE TABLE sku_attribute (
    sku_id      BIGINT NOT NULL,
    code        VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    value       VARCHAR(255),
    unit        VARCHAR(255),
    value_type  VARCHAR(32) NOT NULL,
    FOREIGN KEY (sku_id) REFERENCES sku (id) ON DELETE CASCADE
);

CREATE TABLE sku_bundle_component (
    sku_id            BIGINT NOT NULL,
    component_sku_id  BIGINT NOT NULL,
    quantity          INTEGER NOT NULL,
    FOREIGN KEY (sku_id) REFERENCES sku (id) ON DELETE CASCADE
);

-- ========== goods ==========
CREATE TABLE goods (
    id             BIGSERIAL PRIMARY KEY,
    platform_sku   VARCHAR(255) NOT NULL,
    related_sku_code VARCHAR(255),
    sales_id       VARCHAR(255) NOT NULL,
    name           VARCHAR(255) NOT NULL,
    sales_status   VARCHAR(32) NOT NULL,
    sales_platform VARCHAR(255) NOT NULL,
    created_at     TIMESTAMP NOT NULL,
    updated_at     TIMESTAMP NOT NULL
);
CREATE UNIQUE INDEX uk_goods_platform_sku ON goods (platform_sku);
CREATE INDEX idx_goods_related_sku_code ON goods (related_sku_code);
CREATE INDEX idx_goods_sales_status ON goods (sales_status);

CREATE TABLE goods_product_attribute_group_code (
    goods_id    BIGINT NOT NULL,
    group_code  VARCHAR(255),
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);

CREATE TABLE goods_extra_product_attribute_code (
    goods_id        BIGINT NOT NULL,
    attribute_code  VARCHAR(255),
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);

CREATE TABLE goods_product_attribute (
    goods_id    BIGINT NOT NULL,
    code        VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    value       VARCHAR(255),
    unit        VARCHAR(255),
    value_type  VARCHAR(32) NOT NULL,
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);

CREATE TABLE goods_platform_attribute_group_code (
    goods_id    BIGINT NOT NULL,
    group_code  VARCHAR(255),
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);

CREATE TABLE goods_extra_platform_attribute_code (
    goods_id        BIGINT NOT NULL,
    attribute_code  VARCHAR(255),
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);

CREATE TABLE goods_platform_attribute (
    goods_id    BIGINT NOT NULL,
    code        VARCHAR(255) NOT NULL,
    name        VARCHAR(255) NOT NULL,
    value       VARCHAR(255),
    unit        VARCHAR(255),
    value_type  VARCHAR(32) NOT NULL,
    FOREIGN KEY (goods_id) REFERENCES goods (id) ON DELETE CASCADE
);
