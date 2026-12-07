-- 阶段 3 第 2 站：销售订单强制非空 shop_code 并回填默认店铺 WAVESSHOP

ALTER TABLE sales_order ADD COLUMN shop_code VARCHAR(64);
UPDATE sales_order SET shop_code = 'WAVESSHOP' WHERE shop_code IS NULL;
ALTER TABLE sales_order ALTER COLUMN shop_code SET NOT NULL;

CREATE INDEX idx_sales_order_shop_code ON sales_order (shop_code);
