-- waves-logistics 初始 schema：物流渠道、运费模板、运单（含事件日志）、多包裹货件（含箱/箱明细）。
-- 字段定义与 waves-logistics/.../entity/*.kt 的 JPA 注解一一对应。
-- 任何字段演进都通过追加 V<next>__xxx.sql 实现，禁止修改本文件。

-- ========== logistics_channel ==========
CREATE TABLE logistics_channel (
    id           BIGSERIAL   PRIMARY KEY,
    code         VARCHAR(255) NOT NULL,
    name         VARCHAR(255) NOT NULL,
    carrier      VARCHAR(255) NOT NULL,
    type         VARCHAR(32)  NOT NULL,
    enabled      BOOLEAN      NOT NULL,
    created_at   TIMESTAMP    NOT NULL,
    updated_at   TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX uk_logistics_channel_code ON logistics_channel (code);

CREATE TABLE logistics_channel_supported_attribute (
    channel_id     BIGINT       NOT NULL,
    attribute_code VARCHAR(255),
    FOREIGN KEY (channel_id) REFERENCES logistics_channel (id) ON DELETE CASCADE
);

-- ========== freight_template ==========
CREATE TABLE freight_template (
    id                      BIGSERIAL      PRIMARY KEY,
    code                    VARCHAR(255)   NOT NULL,
    channel_code            VARCHAR(255)   NOT NULL,
    destination_zone        VARCHAR(255)   NOT NULL,
    first_weight            NUMERIC(19, 4) NOT NULL,
    first_weight_price      NUMERIC(19, 4) NOT NULL,
    additional_weight       NUMERIC(19, 4) NOT NULL,
    additional_weight_price NUMERIC(19, 4) NOT NULL,
    created_at              TIMESTAMP      NOT NULL,
    updated_at              TIMESTAMP      NOT NULL
);
CREATE UNIQUE INDEX uk_freight_template_code               ON freight_template (code);
CREATE UNIQUE INDEX uk_freight_template_channel_zone       ON freight_template (channel_code, destination_zone);
CREATE INDEX        idx_freight_template_channel_code      ON freight_template (channel_code);

-- ========== shipment ==========
CREATE TABLE shipment (
    id                 BIGSERIAL      PRIMARY KEY,
    shipment_code      VARCHAR(255)   NOT NULL,
    package_code       VARCHAR(255)   NOT NULL,
    channel_code       VARCHAR(255)   NOT NULL,
    tracking_no        VARCHAR(255)   NOT NULL,
    status             VARCHAR(32)    NOT NULL,
    freight            NUMERIC(19, 4),
    destination_country VARCHAR(255)  NOT NULL,
    destination_zone   VARCHAR(255)   NOT NULL,
    weight             NUMERIC(19, 4),
    created_at         TIMESTAMP      NOT NULL,
    updated_at         TIMESTAMP      NOT NULL
);
CREATE UNIQUE INDEX uk_shipment_code         ON shipment (shipment_code);
CREATE UNIQUE INDEX uk_shipment_package_code ON shipment (package_code);
CREATE INDEX        idx_shipment_channel_code ON shipment (channel_code);

CREATE TABLE shipment_logistics_attribute (
    shipment_id     BIGINT       NOT NULL,
    attribute_code  VARCHAR(255),
    FOREIGN KEY (shipment_id) REFERENCES shipment (id) ON DELETE CASCADE
);

-- ========== shipment_event ==========
CREATE TABLE shipment_event (
    id            BIGSERIAL   PRIMARY KEY,
    shipment_code VARCHAR(255) NOT NULL,
    event_time    TIMESTAMP   NOT NULL,
    location      VARCHAR(255) NOT NULL,
    description   TEXT        NOT NULL,
    status_code   VARCHAR(64),
    created_at    TIMESTAMP   NOT NULL,
    updated_at    TIMESTAMP   NOT NULL,
    shipment_id   BIGINT      NOT NULL,
    CONSTRAINT fk_shipment_event_shipment
        FOREIGN KEY (shipment_id) REFERENCES shipment (id) ON DELETE CASCADE
);
CREATE INDEX idx_shipment_event_shipment_id ON shipment_event (shipment_id);
CREATE INDEX idx_shipment_event_code       ON shipment_event (shipment_code);

-- ========== multi_package_shipment ==========
CREATE TABLE multi_package_shipment (
    id                        BIGSERIAL      PRIMARY KEY,
    shipment_code             VARCHAR(255)   NOT NULL,
    channel_code              VARCHAR(255)   NOT NULL,
    tracking_no               VARCHAR(255)   NOT NULL,
    destination_warehouse_code VARCHAR(255)  NOT NULL,
    destination_country       VARCHAR(255)   NOT NULL,
    destination_zone          VARCHAR(255)   NOT NULL,
    weight                    NUMERIC(19, 4),
    freight                   NUMERIC(19, 4),
    status                    VARCHAR(32)    NOT NULL,
    dispatched_at             TIMESTAMP,
    completed_at              TIMESTAMP,
    created_at                TIMESTAMP      NOT NULL,
    updated_at                TIMESTAMP      NOT NULL
);
CREATE UNIQUE INDEX uk_multi_package_shipment_code ON multi_package_shipment (shipment_code);
CREATE INDEX        idx_multi_package_shipment_channel_code ON multi_package_shipment (channel_code);

CREATE TABLE multi_package_shipment_logistics_attribute (
    shipment_id     BIGINT       NOT NULL,
    attribute_code  VARCHAR(255),
    FOREIGN KEY (shipment_id) REFERENCES multi_package_shipment (id) ON DELETE CASCADE
);

-- ========== multi_package_shipment_box ==========
CREATE TABLE multi_package_shipment_box (
    id                 BIGSERIAL   PRIMARY KEY,
    box_code           VARCHAR(255) NOT NULL,
    transfer_order_code VARCHAR(255) NOT NULL,
    status             VARCHAR(32)  NOT NULL,
    dispatched_at      TIMESTAMP,
    delivered_at       TIMESTAMP,
    created_at         TIMESTAMP   NOT NULL,
    updated_at         TIMESTAMP   NOT NULL,
    shipment_id        BIGINT      NOT NULL,
    CONSTRAINT fk_mps_box_shipment
        FOREIGN KEY (shipment_id) REFERENCES multi_package_shipment (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_mps_box_code    ON multi_package_shipment_box (box_code);
CREATE INDEX        idx_mps_box_shipment ON multi_package_shipment_box (shipment_id);

-- ========== multi_package_shipment_box_item ==========
CREATE TABLE multi_package_shipment_box_item (
    id        BIGSERIAL   PRIMARY KEY,
    sku_code  VARCHAR(255) NOT NULL,
    quantity  INTEGER     NOT NULL,
    created_at TIMESTAMP  NOT NULL,
    updated_at TIMESTAMP  NOT NULL,
    box_id    BIGINT      NOT NULL,
    CONSTRAINT fk_mps_box_item_box
        FOREIGN KEY (box_id) REFERENCES multi_package_shipment_box (id) ON DELETE CASCADE
);
CREATE INDEX idx_mps_box_item_box ON multi_package_shipment_box_item (box_id);
CREATE INDEX idx_mps_box_item_sku ON multi_package_shipment_box_item (sku_code);
