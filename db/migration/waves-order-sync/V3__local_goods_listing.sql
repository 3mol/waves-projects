-- waves-order-sync 本地商品刊登只读镜像（消费 GoodsListingChanged 维护，彻底替代 goods-client Feign）
CREATE TABLE local_goods_listing (
    id               BIGSERIAL PRIMARY KEY,
    shop_code        VARCHAR(64)   NOT NULL,
    platform_sku     VARCHAR(255)  NOT NULL,
    sales_platform   VARCHAR(32)   NOT NULL,
    related_sku_code VARCHAR(128)  NULL,
    sales_status     VARCHAR(32)   NOT NULL,
    created_at       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_local_goods_listing_shop_sku UNIQUE (shop_code, platform_sku)
);

CREATE INDEX idx_local_goods_listing_status ON local_goods_listing (sales_status, shop_code);
