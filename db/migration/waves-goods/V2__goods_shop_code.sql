-- 阶段 3 第 2 站：商品刊登强制非空 shop_code 与 (shop_code, platform_sku) 联合唯一索引

ALTER TABLE goods ADD COLUMN shop_code VARCHAR(64);
UPDATE goods SET shop_code = 'WAVESSHOP' WHERE shop_code IS NULL;
ALTER TABLE goods ALTER COLUMN shop_code SET NOT NULL;

DROP INDEX uk_goods_platform_sku;
CREATE UNIQUE INDEX uk_goods_shop_platform_sku ON goods (shop_code, platform_sku);
CREATE INDEX idx_goods_shop_code ON goods (shop_code);
CREATE INDEX idx_goods_shop_status ON goods (shop_code, sales_status);
