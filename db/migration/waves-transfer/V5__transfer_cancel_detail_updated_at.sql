-- 补 transfer_cancel_detail.updated_at：实体继承 BaseEntity（createdAt/updatedAt 均为
-- 非空列），V3 建表时漏了 updated_at，db profile 下 ddl-auto=validate 启动失败。
ALTER TABLE transfer_cancel_detail ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT now();
