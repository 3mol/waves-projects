-- waves-order 销售订单异常态支持（未匹配商品自动补拉与解锁闭环，阶段 3 第 5 站 2/5）
ALTER TABLE sales_order ADD COLUMN abnormal_reason VARCHAR(64) NULL;
ALTER TABLE sales_order ADD COLUMN abnormal_detail TEXT NULL;
CREATE INDEX idx_sales_order_shop_status ON sales_order (shop_code, status);
