-- waves-order 初始 schema：销售订单、订单明细、履约单、履约明细、包裹、包裹明细。
-- 字段定义与 waves-order/.../entity/*.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

-- ========== sales_order ==========
CREATE TABLE sales_order (
    id                  BIGSERIAL       PRIMARY KEY,
    sales_order_code    VARCHAR(64)     NOT NULL,
    platform_order_no   VARCHAR(128)    NOT NULL,
    sales_platform      VARCHAR(32)     NOT NULL,
    status              VARCHAR(32)     NOT NULL,
    total_amount        NUMERIC(18, 4)  NOT NULL,
    created_at          TIMESTAMP       NOT NULL,
    updated_at          TIMESTAMP       NOT NULL
);
CREATE UNIQUE INDEX idx_sales_order_code              ON sales_order (sales_order_code);
CREATE INDEX        idx_sales_order_platform_order_no ON sales_order (platform_order_no);

-- ========== sales_order_item ==========
CREATE TABLE sales_order_item (
    id              BIGSERIAL       PRIMARY KEY,
    sales_order_id  BIGINT          NOT NULL,
    platform_sku    VARCHAR(64)     NOT NULL,
    product_sku     VARCHAR(64)     NOT NULL,
    quantity        INTEGER         NOT NULL,
    unit_price      NUMERIC(18, 4)  NOT NULL,
    created_at      TIMESTAMP       NOT NULL,
    updated_at      TIMESTAMP       NOT NULL,
    CONSTRAINT fk_sales_order_item_sales_order
        FOREIGN KEY (sales_order_id) REFERENCES sales_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_sales_order_item_sku         ON sales_order_item (platform_sku);
CREATE INDEX idx_sales_order_item_product_sku ON sales_order_item (product_sku);
CREATE INDEX idx_sales_order_item_sales_order ON sales_order_item (sales_order_id);

-- ========== fulfillment_order ==========
CREATE TABLE fulfillment_order (
    id                      BIGSERIAL   PRIMARY KEY,
    fulfillment_order_code  VARCHAR(64) NOT NULL,
    sales_order_code        VARCHAR(64) NOT NULL,
    warehouse_code          VARCHAR(32) NOT NULL,
    outbound_order_code     VARCHAR(64),
    status                  VARCHAR(32) NOT NULL,
    created_at              TIMESTAMP   NOT NULL,
    updated_at              TIMESTAMP   NOT NULL
);
CREATE UNIQUE INDEX idx_fulfillment_order_code              ON fulfillment_order (fulfillment_order_code);
CREATE INDEX        idx_fulfillment_order_sales_order_code  ON fulfillment_order (sales_order_code);
CREATE INDEX        idx_fulfillment_order_outbound          ON fulfillment_order (outbound_order_code);

-- ========== fulfillment_item ==========
CREATE TABLE fulfillment_item (
    id                    BIGSERIAL   PRIMARY KEY,
    fulfillment_order_id  BIGINT      NOT NULL,
    sku_code              VARCHAR(64) NOT NULL,
    quantity              INTEGER     NOT NULL,
    created_at            TIMESTAMP   NOT NULL,
    updated_at            TIMESTAMP   NOT NULL,
    CONSTRAINT fk_fulfillment_item_fulfillment_order
        FOREIGN KEY (fulfillment_order_id) REFERENCES fulfillment_order (id) ON DELETE CASCADE
);
CREATE INDEX idx_fulfillment_item_sku        ON fulfillment_item (sku_code);
CREATE INDEX idx_fulfillment_item_fulfillment ON fulfillment_item (fulfillment_order_id);

-- ========== package ==========
CREATE TABLE package (
    id                       BIGSERIAL       PRIMARY KEY,
    package_code             VARCHAR(64)     NOT NULL,
    fulfillment_order_code   VARCHAR(64)     NOT NULL,
    weight                   NUMERIC(18, 4),
    shipment_code            VARCHAR(64),
    status                   VARCHAR(32)     NOT NULL,
    created_at               TIMESTAMP       NOT NULL,
    updated_at               TIMESTAMP       NOT NULL
);
CREATE UNIQUE INDEX idx_package_code                ON package (package_code);
CREATE INDEX        idx_package_fulfillment_code    ON package (fulfillment_order_code);
CREATE INDEX        idx_package_shipment_code       ON package (shipment_code);

-- ========== package_item ==========
CREATE TABLE package_item (
    id            BIGSERIAL   PRIMARY KEY,
    package_id    BIGINT      NOT NULL,
    sku_code      VARCHAR(64) NOT NULL,
    quantity      INTEGER     NOT NULL,
    created_at    TIMESTAMP   NOT NULL,
    updated_at    TIMESTAMP   NOT NULL,
    CONSTRAINT fk_package_item_package
        FOREIGN KEY (package_id) REFERENCES package (id) ON DELETE CASCADE
);
CREATE INDEX idx_package_item_sku     ON package_item (sku_code);
CREATE INDEX idx_package_item_package ON package_item (package_id);
